#!/usr/bin/env bash
# Overnight sweep: 2× runs of each skill (gpt-creator/koog, claude-creator/koog)
# against all 15 koog-bench tasks, with --no-skill-hint so the agent must
# discover the skill via codex's native auto-discovery (~/.agents/skills/).
#
# 4 sweeps × 15 tasks × ~5 min/task ≈ 5 hours, comfortably overnight.
#
# Usage:
#   export OPENAI_API_KEY=...
#   export ANTHROPIC_API_KEY=...                # required by start_container
#   export OPENAI_MODEL=gpt-5.4-2026-03-05      # pin the model
#   scripts/overnight_skill_sweep.sh

set -uo pipefail   # not -e: one bad task shouldn't kill the whole sweep

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PROJECT_ROOT="$(cd "$REPO_ROOT/.." && pwd)"
LOG_DIR="$REPO_ROOT/results/codex/_reports/overnight_logs"
mkdir -p "$LOG_DIR"

# (skill_path, run_label) pairs — sequential, one after another.
SWEEPS=(
    "$PROJECT_ROOT/skills/gpt-creator/koog|gpt-5.4-with-gpt-skill-1"
    "$PROJECT_ROOT/skills/gpt-creator/koog|gpt-5.4-with-gpt-skill-2"
    "$PROJECT_ROOT/skills/claude-creator/koog|gpt-5.4-with-claude-skill-1"
    "$PROJECT_ROOT/skills/claude-creator/koog|gpt-5.4-with-claude-skill-2"
)

# Sanity-check the skills exist before kicking off a 5-hour run.
for entry in "${SWEEPS[@]}"; do
    skill_path="${entry%%|*}"
    if [[ ! -f "$skill_path/SKILL.md" ]]; then
        echo "ERROR: $skill_path/SKILL.md not found — aborting before sweep starts."
        exit 1
    fi
done

# Sanity-check required env vars.
: "${OPENAI_API_KEY:?must be set}"
: "${ANTHROPIC_API_KEY:?must be set (start_container validates it even for codex)}"
: "${OPENAI_MODEL:?set e.g. gpt-5.4-2026-03-05 to pin the model}"

START_TS="$(date -u +%Y%m%dT%H%M%SZ)"
MASTER_LOG="$LOG_DIR/sweep_${START_TS}.log"

echo "==================================================================="
echo "overnight skill sweep started: $(date)"
echo "OPENAI_MODEL=$OPENAI_MODEL"
echo "master log: $MASTER_LOG"
echo "individual sweep logs in: $LOG_DIR"
echo "==================================================================="
exec > >(tee -a "$MASTER_LOG") 2>&1

for entry in "${SWEEPS[@]}"; do
    skill_path="${entry%%|*}"
    run_label="${entry##*|}"
    sweep_log="$LOG_DIR/${run_label}_${START_TS}.log"

    echo ""
    echo "==================================================================="
    echo "[$(date '+%H:%M:%S')]  STARTING  $run_label"
    echo "  skill:     $skill_path"
    echo "  log:       $sweep_log"
    echo "==================================================================="

    # `all` expands to every task id in bench.config.yaml inside eval.py.
    # --no-skill-hint = pure auto-discovery test.
    "$REPO_ROOT/scripts/eval.py" all \
        --agent codex \
        --with-skill "$skill_path" \
        --no-skill-hint \
        --run-label "$run_label" \
        > "$sweep_log" 2>&1
    rc=$?

    echo "[$(date '+%H:%M:%S')]  FINISHED $run_label  (exit=$rc)"
    # eval.py exits non-zero if any task didn't pass — that's expected on a
    # benchmark, so don't abort the next sweep just because this one had failures.
done

echo ""
echo "==================================================================="
echo "overnight sweep complete: $(date)"
echo "==================================================================="
echo ""
echo "Quick score summary (latest row per task per label):"
for entry in "${SWEEPS[@]}"; do
    run_label="${entry##*|}"
    csv="$REPO_ROOT/results/codex/$run_label/_reports/grades.csv"
    if [[ -f "$csv" ]]; then
        python3 -c "
import csv
rows = list(csv.DictReader(open('$csv')))
latest = {}
for r in rows:
    t = r['task']
    if t not in latest or r['timestamp_utc'] > latest[t]['timestamp_utc']:
        latest[t] = r
e = sum(int(r['earned']) for r in latest.values())
t = sum(int(r['total']) for r in latest.values())
pct = (100.0 * e / t) if t else 0.0
print(f'  $run_label: {e}/{t} ({pct:.1f}%) across {len(latest)} tasks')
"
    else
        echo "  $run_label: (no grades.csv found)"
    fi
done