#!/usr/bin/env bash
# Overnight sweep across spring-ai-bench and langgraph-bench.
#
# Layout (per task, 3 repetitions each):
#
#   spring-ai-bench/  (5 tasks × 2 conditions × 3 reps = 30 runs)
#     baseline                no skill, --no-web
#     spring-ai-skill         skills/spring-ai, --no-skill-hint, --no-web
#
#   langgraph-bench/  (5 tasks × 3 conditions × 3 reps = 45 runs)
#     baseline                no skill, --no-web
#     fundamentals            skills/langgraph-fundamentals, --no-skill-hint, --no-web
#     docs-web                skills/langgraph-docs, --no-skill-hint, --web-allow-from-skill
#
# Total: 75 runs at codex + reasoning=medium ≈ 5 min/run ≈ 6.5 h wall time.
# Budget roughly $25–35 in codex tokens (varies with task complexity).
#
# Loop order is task → repetition → condition. This way, if the script is
# killed midway, the tasks that completed have all three repetitions of all
# conditions — giving usable variance estimates immediately, rather than one
# rep for every task.
#
# Usage:
#   export OPENAI_API_KEY=...                  # required for codex auth
#   export ANTHROPIC_API_KEY=...               # start_container validates it even for codex
#   export OPENAI_MODEL=gpt-5.4-2026-03-05     # pin the model (optional)
#   ./overnight_sweep.sh                       # run all
#   ./overnight_sweep.sh --langgraph-only      # skip spring-ai
#   ./overnight_sweep.sh --spring-only         # skip langgraph
#   ./overnight_sweep.sh --reps 1              # smoke run, 1 rep per condition
#
# Per-run results land under:
#   <bench>/results/codex/<condition>-r<N>/<task-id>/...
#
# Cross-run aggregation: scripts/score.py inside each bench reads
# results/codex/*/...rubric.json and produces a leaderboard.

set -uo pipefail   # NOT -e: one bad task shouldn't kill the whole sweep

REPO_ROOT="$(cd "$(dirname "$0")" && pwd)"
LOG_DIR="$REPO_ROOT/_sweep_logs/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$LOG_DIR"

# ---------- argument parsing ----------

REPS=1
RUN_SPRING=true
RUN_LANGGRAPH=true
AGENT="codex"
REASONING="medium"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --reps)            REPS="$2";  shift 2 ;;
        --spring-only)     RUN_LANGGRAPH=false; shift ;;
        --langgraph-only)  RUN_SPRING=false;    shift ;;
        --agent)           AGENT="$2"; shift 2 ;;
        --reasoning)       REASONING="$2"; shift 2 ;;
        -h|--help)
            sed -n '2,30p' "$0"; exit 0 ;;
        *)
            echo "unknown arg: $1"; exit 1 ;;
    esac
done

# ---------- env / path sanity checks ----------

: "${OPENAI_API_KEY:?must be set (codex auth)}"
: "${ANTHROPIC_API_KEY:?must be set (start_container validates it even for codex)}"

check_skill() {
    local path="$1"
    if [[ ! -f "$path/SKILL.md" ]]; then
        echo "ERROR: $path/SKILL.md not found — aborting before sweep starts." >&2
        exit 1
    fi
}

if [[ "$RUN_SPRING" == true ]]; then
    check_skill "$REPO_ROOT/skills/spring-ai"
fi
if [[ "$RUN_LANGGRAPH" == true ]]; then
    check_skill "$REPO_ROOT/skills/langgraph-fundamentals"
    check_skill "$REPO_ROOT/skills/langgraph-docs"
fi

# ---------- helpers ----------

# Task list per bench. Sort -V keeps the natural numeric order (1, 2, 10).
spring_tasks() {
    ls "$REPO_ROOT/spring-ai-bench/tasks/" | grep -E '^[0-9]+-' | sort -V
}
langgraph_tasks() {
    ls "$REPO_ROOT/langgraph-bench/tasks/" | grep -E '^[0-9]+-' | sort -V
}

# Global run counter + timing for the progress banner.
TOTAL_RUNS=0
SWEEP_START=$SECONDS

# run_eval <bench-dir> <task-id> <run-label> [extra-args...]
# Always logs a per-run line; never aborts the sweep on failure.
run_eval() {
    local bench="$1"; local task="$2"; local label="$3"; shift 3
    TOTAL_RUNS=$((TOTAL_RUNS + 1))
    local run_log="$LOG_DIR/${bench}_${task}_${label}.log"
    local start=$SECONDS

    echo
    echo "─── [#$TOTAL_RUNS] $bench / $task / $label ───"
    echo "    log: $run_log"

    python3 "$REPO_ROOT/$bench/scripts/eval.py" "$task" \
        --agent "$AGENT" --reasoning "$REASONING" \
        --run-label "$label" \
        "$@" \
        > "$run_log" 2>&1 \
        && status="OK" || status="FAIL"

    local elapsed=$((SECONDS - start))
    echo "    $status  in ${elapsed}s  (sweep total: $((SECONDS - SWEEP_START))s)"
}

# ---------- spring-ai sweep ----------

run_spring_task() {
    local task="$1"; local rep="$2"
    run_eval spring-ai-bench "$task" "baseline-r${rep}" \
        --no-web
    run_eval spring-ai-bench "$task" "spring-ai-skill-r${rep}" \
        --with-skill "$REPO_ROOT/skills/spring-ai" --no-skill-hint --no-web
}

# ---------- langgraph sweep ----------

run_langgraph_task() {
    local task="$1"; local rep="$2"
    run_eval langgraph-bench "$task" "baseline-r${rep}" \
        --no-web
    run_eval langgraph-bench "$task" "fundamentals-r${rep}" \
        --with-skill "$REPO_ROOT/skills/langgraph-fundamentals" \
        --no-skill-hint --no-web
    run_eval langgraph-bench "$task" "docs-web-r${rep}" \
        --with-skill "$REPO_ROOT/skills/langgraph-docs" \
        --no-skill-hint --web-allow-from-skill
}

# ---------- main loop ----------

echo
echo "╔══════════════════════════════════════════════════════════════════════╗"
echo "║ AgentSkillsBench overnight sweep                                     ║"
echo "║   agent:       $AGENT"
echo "║   reasoning:   $REASONING"
echo "║   reps:        $REPS"
echo "║   spring-ai:   $RUN_SPRING"
echo "║   langgraph:   $RUN_LANGGRAPH"
echo "║   log dir:     $LOG_DIR"
echo "╚══════════════════════════════════════════════════════════════════════╝"

if [[ "$RUN_SPRING" == true ]]; then
    echo
    echo "═══ Spring AI sweep ═══"
    for task in $(spring_tasks); do
        for rep in $(seq 1 "$REPS"); do
            run_spring_task "$task" "$rep"
        done
    done
fi

if [[ "$RUN_LANGGRAPH" == true ]]; then
    echo
    echo "═══ LangGraph sweep ═══"
    for task in $(langgraph_tasks); do
        for rep in $(seq 1 "$REPS"); do
            run_langgraph_task "$task" "$rep"
        done
    done
fi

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
echo "To inspect results:"
if [[ "$RUN_SPRING" == true ]]; then
    echo "  spring-ai-bench/results/$AGENT/{baseline,spring-ai-skill}-r{1..$REPS}/_reports/grades.csv"
fi
if [[ "$RUN_LANGGRAPH" == true ]]; then
    echo "  langgraph-bench/results/$AGENT/{baseline,fundamentals,docs-web}-r{1..$REPS}/_reports/grades.csv"
fi