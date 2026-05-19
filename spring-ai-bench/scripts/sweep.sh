#!/usr/bin/env bash
# spring-ai-bench: codex + claude-code, baseline + with-skill, 3 reps each.
#
# Conditions (per agent):
#   baseline    no skill, --no-web
#   skill       skills/spring-ai, --no-skill-hint, --web-allow-from-skill
#
# Loop order is rep → agent → condition, so if the sweep is interrupted you
# get complete rep coverage for whatever finished (rather than partial reps
# across all agents).
#
# Total: 2 agents × 2 conditions × 3 reps × 5 tasks = 60 task runs.
# Each task runs both phases (agent + grader), expect ~4-5 h wall time.
#
# Outputs:
#   spring-ai-bench/results/codex/{baseline,skill}-r{1..3}/...
#   spring-ai-bench/results/claude-code/{baseline,skill}-r{1..3}/...
#   spring-ai-bench/_sweep_logs/<UTC-ts>/<agent>_<label>.log   (per-sweep stdout)
#
# Usage:
#   export OPENAI_API_KEY=...
#   export ANTHROPIC_API_KEY=...
#   ./spring-ai-bench/scripts/sweep.sh
#
# WARNING: overwrites existing run-labels {baseline,skill}-r{1,2,3} under each
# agent's results dir. Rename them first if you want to preserve prior data.

set -uo pipefail

SCRIPTS_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SCRIPTS_DIR/../.." && pwd)"
SKILL="$REPO_ROOT/skills/spring-ai"
EVAL="$SCRIPTS_DIR/eval.py"
LOG_DIR="$REPO_ROOT/spring-ai-bench/_sweep_logs/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$LOG_DIR"

: "${OPENAI_API_KEY:?must be set (codex auth)}"
: "${ANTHROPIC_API_KEY:?must be set (claude-code; also validated for codex container)}"

[[ -f "$SKILL/SKILL.md" ]] || {
    echo "ERROR: $SKILL/SKILL.md not found — aborting before sweep starts" >&2
    exit 1
}
[[ -f "$EVAL" ]] || {
    echo "ERROR: $EVAL not found" >&2
    exit 1
}

run() {
    local agent="$1" label="$2"
    shift 2
    local log="$LOG_DIR/${agent}_${label}.log"
    local start=$SECONDS
    echo
    echo "═══ $agent / $label ═══"
    echo "  log: $log"
    if python3 "$EVAL" all --agent "$agent" --run-label "$label" "$@" \
       > "$log" 2>&1; then
        echo "  OK in $((SECONDS - start))s"
    else
        echo "  FAIL in $((SECONDS - start))s (see $log)"
    fi
}

START=$SECONDS

for rep in 1 2 3; do
    # codex baseline (cheap-ish; --reasoning medium to match prior runs)
    run codex       "baseline-r${rep}" --reasoning medium --no-web

    # codex with skill
    run codex       "skill-r${rep}"    --reasoning medium \
                                       --with-skill "$SKILL" \
                                       --no-skill-hint --web-allow-from-skill

    # claude-code baseline
    run claude-code "baseline-r${rep}" --no-web

    # claude-code with skill
    run claude-code "skill-r${rep}"    --with-skill "$SKILL" \
                                       --no-skill-hint --web-allow-from-skill
done

ELAPSED=$((SECONDS - START))
echo
echo "═══ Sweep done in $((ELAPSED / 3600))h $(((ELAPSED % 3600) / 60))m ═══"
echo "  logs:   $LOG_DIR"
echo "  grades:"
echo "    spring-ai-bench/results/codex/{baseline,skill}-r{1..3}/_reports/grades.csv"
echo "    spring-ai-bench/results/claude-code/{baseline,skill}-r{1..3}/_reports/grades.csv"
