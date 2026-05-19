#!/usr/bin/env bash
set -euo pipefail

AGENT_NAME="${1:?usage: scripts/run_all.sh <agent-name> [golden|submission]}"
MODE="${2:-submission}"

cd "$(dirname "$0")/.."
OUT_DIR="results/${AGENT_NAME}"
mkdir -p "$OUT_DIR"

python3 - "$AGENT_NAME" "$MODE" <<'PY'
import json
import subprocess
import sys
from pathlib import Path

import yaml

agent_name = sys.argv[1]
mode = sys.argv[2]
root = Path(".")
out_dir = root / "results" / agent_name
out_dir.mkdir(parents=True, exist_ok=True)

bench = yaml.safe_load((root / "bench.config.yaml").read_text())
summary = []
for task in bench["tasks"]:
    task_id = task["id"]
    cmd = ["scripts/run_task.sh", task_id]
    if mode == "golden":
        cmd.append("golden")
    else:
        cmd.append("submission")
    log_path = out_dir / f"{task_id}.log"
    with log_path.open("w") as log:
        proc = subprocess.run(cmd, stdout=log, stderr=subprocess.STDOUT, check=False)
    summary.append({"task": task_id, "status": "pass" if proc.returncode == 0 else "fail"})

(out_dir / "summary.json").write_text(json.dumps(summary, indent=2))
print(f"Wrote {(out_dir / 'summary.json')}")
PY
