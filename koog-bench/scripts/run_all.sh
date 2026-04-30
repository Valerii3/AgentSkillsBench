#!/usr/bin/env bash
# Iterate over every task in bench.config.yaml, run its submission tests,
# and emit a results/{agent}/summary.json file.
#
# Usage: scripts/run_all.sh <agent-name>
set -euo pipefail

AGENT_NAME="${1:?usage: run_all.sh <agent-name>}"
cd "$(dirname "$0")/.."

OUT_DIR="results/${AGENT_NAME}"
mkdir -p "$OUT_DIR"

TASKS=$(yq '.tasks[].id' bench.config.yaml)

echo "[" > "$OUT_DIR/summary.json"
first=1
for id in $TASKS; do
    id="${id//\"/}"
    echo "=== ${id} ==="
    if ./gradlew ":tasks:${id}:submissionTest" --console=plain > "$OUT_DIR/${id}.log" 2>&1; then
        status="pass"
    else
        status="fail"
    fi
    [[ $first -eq 0 ]] && echo "," >> "$OUT_DIR/summary.json"
    printf '  {"task":"%s","status":"%s"}' "$id" "$status" >> "$OUT_DIR/summary.json"
    first=0
done
echo "" >> "$OUT_DIR/summary.json"
echo "]" >> "$OUT_DIR/summary.json"

echo "Wrote $OUT_DIR/summary.json"
