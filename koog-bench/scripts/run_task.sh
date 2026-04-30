#!/usr/bin/env bash
# Run a single task's submission tests and emit a JSON result.
#
# Usage: scripts/run_task.sh <task-id> [--golden]
#   --golden  Run against tasks/<id>/solution/ instead of tasks/<id>/submission/.
set -euo pipefail

TASK_ID="${1:?usage: run_task.sh <task-id> [--golden]}"
MODE="${2:-submission}"

cd "$(dirname "$0")/.."

if [[ "$MODE" == "--golden" ]]; then
    ./gradlew ":tasks:${TASK_ID}:goldenTest" --console=plain
else
    if [[ ! -d "tasks/${TASK_ID}/submission/src" ]]; then
        echo "ERROR: tasks/${TASK_ID}/submission/src is empty. Drop candidate code there first." >&2
        exit 2
    fi
    ./gradlew ":tasks:${TASK_ID}:submissionTest" --console=plain
fi
