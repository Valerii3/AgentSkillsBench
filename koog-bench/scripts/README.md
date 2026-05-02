# koog-bench eval pipeline

End-to-end evaluation: spin up a Docker sandbox, give a coding agent the task
instruction, let it write code into `submission/`, then run the rubric.

Supported agents: `claude-code`, `codex`. Results are kept under
`results/<agent>/...` so multiple agents can be benchmarked side-by-side and
compared via `scripts/score.py`.

## Layout produced

```
results/
  claude-code/
    00-demo/
      claude-code.log                # full CLI transcript
      claude-code_thinking/
        home_dev_.claude_projects_..._<session>.jsonl   # structured tool_use stream
      compiles.log                   # one log per gradle/structural check
      smoke_test.log
    00-demo.rubric.json              # final scored result
    _reports/grades.csv              # cumulative per-run log
  codex/
    00-demo/
      codex.log
      codex_thinking/                # *.jsonl from ~/.codex/sessions (if present)
    00-demo.rubric.json
    _reports/grades.csv
```

The `*_thinking/*.jsonl` files contain the agent's tool-use stream — that's
where you can see *which files* the agent read/wrote in machine-readable form.

## One-time setup

```bash
# 1. Sandbox image (JDK 17 + Gradle + Claude Code CLI + OpenAI Codex CLI)
docker build -t koog-bench-sandbox:latest -f scripts/Dockerfile scripts/

# 2. Python deps for the orchestrator
pip install pyyaml

# 3. Auth: export the API key for whichever agent you want to run
export ANTHROPIC_API_KEY=sk-ant-...   # for --agent claude-code
export OPENAI_API_KEY=sk-...          # for --agent codex
```

## Run the demo task

```bash
# Full loop: build/start container, run agent on instruction.md, grade.
python3 scripts/eval.py 00-demo                    # default: claude-code
python3 scripts/eval.py 00-demo --agent codex      # OpenAI Codex CLI
```

Useful flags:

| flag | purpose |
|---|---|
| `--agent NAME` | which coding agent to run (`claude-code` \| `codex`); also segregates output under `results/<agent>/` |
| `--skip-agent` | don't run the agent; just grade whatever is in `submission/` (good for checking the rubric / smoke-testing the image) |
| `--keep-container` | leave container alive after eval (so you can `docker exec` in to debug) |
| `--no-cache-mount` | don't mount `~/.koog-bench-gradle-cache`; fully isolated but slow first run |
| `--agent-timeout N` | seconds the agent is allowed (default 900) |

## How it works

1. Builds the sandbox image once. Subsequent runs reuse it.
2. Starts a fresh container per task, mounts the koog-bench repo at `/workspace/koog-bench`
   and a host-side gradle cache at `/home/dev/.gradle` to speed up dependency resolution.
3. Wipes `tasks/<id>/submission/src` and re-creates it empty.
4. Invokes `claude` inside the container with a fixed instruction prefix
   (no questions, write into `submission/`, no I/O), passing the task as
   `/tmp/task.md` for the agent to read.
5. Parses `tasks/<id>/rubric.yaml` and runs each check inside the container
   (`gradle` for gradle checks, `rg` for structural greps).
6. Emits `results/<agent>/<id>.rubric.json` in the same shape `scripts/score.py`
   already understands.

## Loop over all tasks (one or more agents)

```bash
# Run every task once per agent. Each agent gets its own results/<agent>/ folder.
for agent in claude-code codex; do
    for t in $(yq '.tasks[].id' bench.config.yaml | tr -d '"'); do
        python3 scripts/eval.py "$t" --agent "$agent"
    done
done

# Cross-agent leaderboard (one row per agent, one column per task).
python3 scripts/score.py results/ > leaderboard.csv
```

## Debugging tips

- First run is slow because gradle has to download Koog deps. Subsequent runs
  reuse the host cache (`~/.koog-bench-gradle-cache`).
- To poke at the container interactively, run with `--keep-container` and:
  ```
  docker exec -it -u dev -w /workspace/koog-bench koog-bench-00-demo-... bash
  ```
- To verify the harness itself works (golden solution → 100%):
  ```
  cp -r tasks/00-demo/solution/src tasks/00-demo/submission/
  python3 scripts/eval.py 00-demo --skip-agent
  ```
