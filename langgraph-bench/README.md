# LangGraph Bench

`langgraph-bench` mirrors the Koog eval loop for small deterministic Python
tasks. A coding agent sees only `instruction.md` and writes `solution.py`; the
grader then runs hidden pytest checks from a separate workspace and saves rubric
results under `results/<agent>/`.

## Layout

```text
langgraph-bench/
+-- bench.config.yaml
+-- scripts/
|   +-- Dockerfile
|   +-- eval.py
|   +-- score.py
+-- tasks/<id>/
    +-- instruction.md       # only file shown to the candidate
    +-- solution.py          # hidden reference solution
    +-- tests/test_task.py   # deterministic pytest harness
    +-- rubric.yaml          # per-check point weights
    +-- requirements.txt
    +-- task.meta.yaml
```

## Run

```bash
cd langgraph-bench
docker build -t langgraph-bench-sandbox:latest -f scripts/Dockerfile scripts/

# Grade the checked-in reference solution without running an agent.
python3 scripts/eval.py all --skip-agent

# Run Codex against one task, then grade.
export OPENAI_API_KEY=...
python3 scripts/eval.py 01-basic-chatbot --agent codex --run-label codex-baseline

# Aggregate leaderboard rows.
python3 scripts/score.py results/ > leaderboard.csv
```

The runner preserves `tasks/<id>/solution.py` as the golden reference. Agent
output is kept in temporary workspaces and copied into
`results/<agent>/<task>/solution.py`, with `diff_vs_solution.diff` beside it.

## Rubrics

Rubric checks currently use `kind: pytest` for behavioral tests and optionally
`kind: structural` for ripgrep checks. The existing tasks are mostly behavioral
pytest checks; there is no Gradle-style compile phase. The runner still writes a
`build_check.log` using pytest collection as a fast sanity check before scoring.
