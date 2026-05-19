#!/usr/bin/env bash
# Koog sweep: 4 runs across 2 self-curated skills and 2 codex models.
#
#   label                 skill              model
#   --------------------- ------------------ ----------------------------
#   gpt-5.4-os-2          skills/own/koog    gpt-5.4-2026-03-05
#   gpt-5.4-mini-os-2     skills/own/koog    gpt-5.4-mini-2026-03-17
#   gpt-5.4-mini-osc-1    skills/own2/koog   gpt-5.4-mini-2026-03-17
#   gpt-5.4-mini-osc-2    skills/own2/koog   gpt-5.4-mini-2026-03-17
#
# Usage:
#   export OPENAI_API_KEY=...
#   export ANTHROPIC_API_KEY=...        # start_container validates it even for codex
#   ./koog_own_sweep.sh                 # all 4 runs, all 15 evaluated koog tasks
#   ./koog_own_sweep.sh 01-payment-status 02-switch   # subset of tasks
#   ./koog_own_sweep.sh --only gpt-5.4-mini-osc-1     # one run only
#
# Results land under koog-bench/results/codex/<label>/<task>/...

set -uo pipefail   # NOT -e — one bad task shouldn't kill the sweep

REPO_ROOT="$(cd "$(dirname "$0")" && pwd)"
LOG_DIR="$REPO_ROOT/_sweep_logs/koog_own_$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$LOG_DIR"

: "${OPENAI_API_KEY:?must be set}"
: "${ANTHROPIC_API_KEY:?must be set}"

# ---------- run table ----------
# Each row:  label | skill_subpath | model
RUNS=(
  "gpt-5.4-os-2|skills/own/koog|gpt-5.4-2026-03-05"
  "gpt-5.4-mini-os-2|skills/own/koog|gpt-5.4-mini-2026-03-17"
  "gpt-5.4-mini-osc-1|skills/own2/koog|gpt-5.4-mini-2026-03-17"
  "gpt-5.4-mini-osc-2|skills/own2/koog|gpt-5.4-mini-2026-03-17"
)

# ---------- argument parsing ----------
ONLY=""
TASKS=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --only) ONLY="$2"; shift 2 ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) TASKS+=("$1"); shift ;;
  esac
done

# Default: all evaluated tasks (everything except 00-demo)
if [[ ${#TASKS[@]} -eq 0 ]]; then
  while IFS= read -r t; do TASKS+=("$t"); done < <(
    ls "$REPO_ROOT/koog-bench/tasks/" | grep -E '^[0-9]+-' | grep -v '^00-demo$' | sort -V
  )
fi

# ---------- skill / model sanity checks ----------
for row in "${RUNS[@]}"; do
  IFS='|' read -r LABEL SKILL MODEL <<< "$row"
  [[ -n "$ONLY" && "$LABEL" != "$ONLY" ]] && continue
  if [[ ! -f "$REPO_ROOT/$SKILL/SKILL.md" ]]; then
    echo "ERROR: $SKILL/SKILL.md not found — aborting." >&2
    exit 1
  fi
done

# ---------- runner ----------
TOTAL_RUNS=0
SWEEP_START=$SECONDS

run_one() {
  local label="$1" skill="$2" model="$3" task="$4"
  TOTAL_RUNS=$((TOTAL_RUNS + 1))
  local run_log="$LOG_DIR/${label}_${task}.log"
  local start=$SECONDS

  echo
  echo "─── [#$TOTAL_RUNS] $label / $task  (model=$model) ───"
  echo "    log: $run_log"

  OPENAI_MODEL="$model" \
  python3 "$REPO_ROOT/koog-bench/scripts/eval.py" "$task" \
    --agent codex --reasoning medium \
    --run-label "$label" \
    --with-skill "$REPO_ROOT/$skill" \
    --no-skill-hint --web-allow-from-skill \
    > "$run_log" 2>&1 \
    && status="OK" || status="FAIL"

  local elapsed=$((SECONDS - start))
  echo "    $status  in ${elapsed}s  (sweep total: $((SECONDS - SWEEP_START))s)"
}

# ---------- main loop ----------
echo
echo "╔══════════════════════════════════════════════════════════════════════╗"
echo "║ Koog self-curated skill sweep                                        ║"
echo "║   runs:       ${#RUNS[@]}  (filter: ${ONLY:-<none>})"
echo "║   tasks/run:  ${#TASKS[@]}"
echo "║   log dir:    $LOG_DIR"
echo "╚══════════════════════════════════════════════════════════════════════╝"

for row in "${RUNS[@]}"; do
  IFS='|' read -r LABEL SKILL MODEL <<< "$row"
  if [[ -n "$ONLY" && "$LABEL" != "$ONLY" ]]; then continue; fi
  echo
  echo "═══ $LABEL  (skill=$SKILL, model=$MODEL) ═══"
  for task in "${TASKS[@]}"; do
    run_one "$LABEL" "$SKILL" "$MODEL" "$task"
  done
done

# ---------- summary ----------
total_elapsed=$((SECONDS - SWEEP_START))
echo
echo "╔══════════════════════════════════════════════════════════════════════╗"
echo "║ Sweep complete                                                       ║"
echo "║   runs:        $TOTAL_RUNS"
echo "║   wall time:   $((total_elapsed / 3600))h $(((total_elapsed % 3600) / 60))m $((total_elapsed % 60))s"
echo "║   logs:        $LOG_DIR"
echo "╚══════════════════════════════════════════════════════════════════════╝"
echo
echo "Inspect with:"
for row in "${RUNS[@]}"; do
  IFS='|' read -r LABEL _ _ <<< "$row"
  if [[ -n "$ONLY" && "$LABEL" != "$ONLY" ]]; then continue; fi
  echo "  ./score.py  koog-bench/results/codex/$LABEL"
  echo "  ./tokens.py koog-bench/results/codex/$LABEL"
done