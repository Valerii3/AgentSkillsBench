#!/usr/bin/env bash
set -euo pipefail

TASK_ID="${1:?usage: scripts/run_task.sh <task-id> [golden|submission]}"
MODE="${2:-submission}"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MVN="${MVN:-mvn}"
if [[ -x "$ROOT_DIR/../spring-ai/mvnw" ]]; then
  MVN="$ROOT_DIR/../spring-ai/mvnw"
fi

if [[ "$MODE" == "golden" ]]; then
  "$MVN" -f "$ROOT_DIR/pom.xml" -pl "tasks/$TASK_ID" clean test
elif [[ "$MODE" == "submission" ]]; then
  "$MVN" -f "$ROOT_DIR/pom.xml" -pl "tasks/$TASK_ID" -Psubmission clean test
else
  echo "mode must be 'golden' or 'submission'" >&2
  exit 2
fi
