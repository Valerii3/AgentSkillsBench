# spring-ai-bench

Benchmark dataset for evaluating coding agents on Spring AI tasks derived from
Tier A tutorial/example candidates.

Each task is self-contained and follows the same benchmark shape used in other
bench suites in this repository:

- `instruction.md` explains the required implementation.
- `rubric.yaml` defines checks and points.
- `task.meta.yaml` records source provenance and concepts.
- `solution/` contains a golden implementation.
- `submission/` is where candidate code is written.
- `tests/` contains deterministic offline checks.

## Layout

```text
spring-ai-bench/
+-- README.md
+-- bench.config.yaml
+-- scripts/
|   +-- Dockerfile
|   +-- eval.py
|   +-- run_task.sh
|   +-- run_all.sh
|   +-- score.py
+-- tasks/
    +-- 01-simple-vector-store/
    +-- 02-chat-client-basic/
    +-- 03-chat-memory-advisor/
    +-- 04-function-tool-callback/
    +-- 05-chain-workflow/
```

## Quick start

```bash
cd spring-ai-bench
scripts/run_task.sh 01-simple-vector-store --golden
scripts/run_task.sh 01-simple-vector-store
scripts/run_all.sh my-agent
```

## Isolated agent evaluation

`scripts/eval.py` mirrors the Koog/LangGraph benchmark pipeline:

- agent phase: one task only, no `tests/`, no `solution/`, no sibling tasks
- grader phase: hidden tests plus candidate `submission/.../Solution.java`
- results under `results/<agent>/<run-label>/`
- per-check logs, rubric JSON, copied submission, diff versus golden, grades CSV,
  and thinking JSONLs when the agent emits them

Build the sandbox image once:

```bash
docker build -t spring-ai-bench-sandbox:latest -f scripts/Dockerfile scripts/
```

Run the checked-in golden solutions:

```bash
python3 scripts/eval.py all --golden --agent codex --run-label golden-smoke
```

Run Codex on one task:

```bash
export OPENAI_API_KEY=...
python3 scripts/eval.py 01-simple-vector-store \
  --agent codex \
  --run-label codex-baseline \
  --no-web
```

Run all tasks:

```bash
python3 scripts/eval.py all --agent codex --run-label codex-baseline --no-web
```

The benchmark POM uses Maven artifacts by default, so a Spring AI source
checkout is not required for normal grading. If you are intentionally testing
against a local snapshot checkout, pass it explicitly:

```bash
python3 scripts/eval.py all \
  --agent codex \
  --spring-ai-root /path/to/spring-ai \
  --run-label codex-baseline
```

The Maven grader expects Spring AI artifacts to be resolvable through Maven
repositories or the local Maven cache.

Aggregate results:

```bash
python3 scripts/score.py results/ > leaderboard.csv
```
