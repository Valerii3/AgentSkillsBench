# koog-bench eval pipeline

End-to-end evaluation: spin up a Docker sandbox, give Claude Code the task
instruction, let it write code into `submission/`, then run the rubric.

## Layout produced

```
results/
  claude-code/
    00-demo/
      claude.log                     # full Claude CLI transcript (--print --verbose)
      claude_thinking/
        home_dev_.claude_projects_..._<session>.jsonl   # structured tool_use stream
      compiles.log                   # one log per gradle/structural check
      smoke_test.log
    00-demo.rubric.json              # final scored result
```

The `claude_thinking/*.jsonl` files contain the assistant messages and `tool_use`
records (Read/Write/Bash/Edit/…) — that's where you can see *which files* Claude
read/wrote in machine-readable form.

## One-time setup

```bash
# 1. Sandbox image (JDK 17 + Gradle + Claude Code CLI)
docker build -t koog-bench-sandbox:latest -f scripts/Dockerfile scripts/

# 2. Python deps for the orchestrator
pip install pyyaml

# 3. Auth: export your Anthropic API key
export ANTHROPIC_API_KEY=sk-ant-...
```

## Run the demo task

```bash
# Full loop: build/start container, run Claude on instruction.md, grade.
python3 scripts/eval.py 00-demo
```

Useful flags:

| flag | purpose |
|---|---|
| `--skip-agent` | don't run Claude; just grade whatever is in `submission/` (good for checking the rubric / smoke-testing the image) |
| `--keep-container` | leave container alive after eval (so you can `docker exec` in to debug) |
| `--no-cache-mount` | don't mount `~/.koog-bench-gradle-cache`; fully isolated but slow first run |
| `--agent-timeout N` | seconds Claude is allowed (default 900) |
| `--agent NAME` | folder name under `results/` (default `claude-code`) |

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

## Loop over all tasks

```bash
for t in $(yq '.tasks[].id' bench.config.yaml | tr -d '"'); do
    python3 scripts/eval.py "$t"
done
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
