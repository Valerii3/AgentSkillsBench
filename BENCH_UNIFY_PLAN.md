# Bench unification plan

Working doc for unifying `koog-bench`, `spring-ai-bench`, and (later) `langgraph-bench`
behind one shared core. Branch: `refactor`.

The goal isn't "delete lines of duplicated code." The goal is:

1. The thesis can honestly say "one harness, three framework adapters" instead of
   "three near-duplicate scripts."
2. Spring and LangGraph gain koog's experimental knobs (`--reasoning`,
   `--no-skill-hint`, `--with-docs`, `--web-allow-from-skill`) for free.
3. The known leaks (`task.meta.yaml`, `--spring-ai-root` role guard) get fixed
   along the way.
4. The existing koog-bench results stay reproducible bit-for-bit.

If any of (1)–(4) become unreachable, we stop, ship the three-script version,
and describe the unified design in the chapter as future work.

---

## Target architecture

```
AgentSkillsBench/
├── agentskillsbench/                 # NEW: shared Python package
│   ├── __init__.py
│   ├── adapter.py                    # FrameworkAdapter protocol + helpers
│   ├── agents.py                     # AgentSpec dataclass + AGENTS registry
│   ├── cli.py                        # argparse, main(), task expansion, sweep summary
│   ├── docker_ops.py                 # start/stop/exec/cp/block_external_web
│   ├── rubric.py                     # CheckResult/TaskResult, run_rubric,
│   │                                   structural check, grades.csv, snapshot
│   ├── runner.py                     # run_one_task (two-phase orchestration)
│   ├── skills.py                     # three-channel injection (workspace copy,
│   │                                   bind-mount, prompt hint) + --no-skill-hint
│   ├── status_poller.py              # StatusPoller, JSONL formatter
│   ├── thinking_collector.py         # collect_thinking_jsonls
│   └── workspace.py                  # WORKSPACES_ROOT mgmt, _ignore_dirty,
│                                       calls adapter for per-framework parts
│
├── koog-bench/scripts/eval.py        # thin: imports core, defines KoogAdapter,
│                                       calls agentskillsbench.cli.main()
├── spring-ai-bench/scripts/eval.py   # thin: ditto with SpringAdapter
├── langgraph-bench/scripts/eval.py   # thin: ditto with LangGraphAdapter (later)
└── tests/
    └── golden/                       # frozen --skip-agent outputs for regression
```

Each bench's `scripts/eval.py` shrinks to ~80 lines: an `Adapter` subclass +
a `if __name__ == "__main__": cli.main(KoogAdapter())` entry point.

The package is named `agentskillsbench` so the thesis name and the import name
match.

### The `FrameworkAdapter` protocol

The minimal interface — anything not listed here is shared core.

```python
class FrameworkAdapter(Protocol):
    name: str                                  # "koog" / "spring-ai" / "langgraph"
    image_tag: str                             # "agentskillsbench-koog:latest"
    dockerfile: Path                           # path to the framework's Dockerfile
    workspace_path: str                        # "/workspace/koog-bench"
    memory_limit: str                          # "4g"
    build_timeout_sec: int                     # 600
    extra_blocklist_hosts: tuple[str, ...]     # ("packages.jetbrains.team",)
    cache_mount: tuple[Path, str] | None       # (host_dir, container_path) or None
    instruction_filename_default: str          # "instruction.md"
    rubric_kinds: frozenset[str]               # {"gradle"} | {"maven"} | {"pytest"}

    def required_task_files(self) -> tuple[str, ...]:
        """Files validate_task() must find under tasks/<id>/."""

    def populate_agent_workspace(
        self, workspace: Path, task_id: str, task_src: Path,
        instruction_filename: str,
    ) -> None:
        """Copy everything the agent should see into `workspace`.
        Must NOT copy tests/, solution/, sibling tasks, or task.meta.yaml."""

    def populate_grader_workspace(
        self, workspace_or_repo: Path, task_id: str,
        candidate_submission: Path,
    ) -> Path:
        """Either mutate the real repo (koog style) or build a fresh
        grader workspace (spring style). Return the path to mount."""

    def run_check(
        self, cid: str, kind: str, command: str, log_path: Path,
    ) -> subprocess.CompletedProcess:
        """Dispatch a rubric `kind` to the framework's build tool."""

    def build_sanity_check_command(self, task_id: str) -> str:
        """Return the compile-only command for the pre-grading sanity check."""
```

Plus three pure-data methods for the leak audit:

```python
    def agent_ships(self, task_id: str) -> list[str]:
        """Names of files this adapter copies to the agent. Used for the
        thesis leakage-audit table. Anything not in this list MUST NOT
        appear in the agent workspace."""

    def grader_extras(self) -> list[str]:
        """Extra mounts/files only the grader gets (e.g. parent POM)."""
```

The leak audit is data, not a sentence in a paper. If the audit table is
generated from `agent_ships()` calls, we can't accidentally drift.

---

## Validation strategy: golden snapshots

The single biggest risk is changing scoring behaviour silently. Mitigation:
**before any refactor**, capture `--skip-agent` outputs for a fixed set of
tasks. After every commit, replay them and diff.

```bash
# Capture
./koog-bench/scripts/eval.py 00-demo 01-payment-status 14-mcp-local-tool \
    --skip-agent --run-label golden-pre
./spring-ai-bench/scripts/eval.py 01-simple-vector-store 03-chat-memory-advisor \
    --skip-agent --run-label golden-pre

# Move into tests/golden/
mkdir -p tests/golden/{koog,spring}
cp koog-bench/results/claude-code/golden-pre/*.rubric.json   tests/golden/koog/
cp koog-bench/results/claude-code/golden-pre/_reports/grades.csv tests/golden/koog/
cp spring-ai-bench/results/claude-code/golden-pre/*.rubric.json   tests/golden/spring/
cp spring-ai-bench/results/claude-code/golden-pre/_reports/grades.csv tests/golden/spring/

# After every refactor commit, regression check:
./koog-bench/scripts/eval.py 00-demo 01-payment-status 14-mcp-local-tool \
    --skip-agent --run-label golden-post
diff -ru tests/golden/koog/ koog-bench/results/claude-code/golden-post/
```

The fields that *legitimately* change between runs (`timestamp_utc`,
`duration_sec`) get scrubbed before diff — write a tiny normalisation script
once, reuse it.

Task choices:
- `00-demo` — smoke test, trivial. If this changes, something fundamental broke.
- `01-payment-status` — single-tool, structural + gradle rubric kinds.
- `14-mcp-local-tool` — MCP integration, exercises a less common code path.
- spring `01` — single rubric check.
- spring `03` — chat-memory, more representative.

`--skip-agent` runs cost zero LLM tokens. We can do this loop dozens of times.

---

## Staged migration

Each stage ends with a green golden-snapshot diff. If it isn't green, the
stage gets reverted, not patched-on-top.

### Stage 0 — Safety nets (½ day)

- [ ] Capture golden snapshots described above.
- [ ] Create `tests/regression.sh` that runs all golden tasks with
  `--skip-agent` and diffs against `tests/golden/`. Exits non-zero on diff.
- [ ] Commit golden snapshots so we have a stable reference point.
- [ ] Tag this commit `pre-unify` so we can always `git diff pre-unify` to see
  the total surface area of the refactor.

### Stage 1 — Bootstrap `agentskillsbench/` (½ day)

- [ ] Create the package skeleton with the module names listed above. All
  modules empty except docstrings.
- [ ] Move the things that have **zero per-framework variance** from
  koog-bench/scripts/eval.py into the core, *without* renaming:
  - `AgentSpec` dataclass + `AGENTS` registry → `agents.py`
  - `_redact_for_log`, `run`, `docker_image_exists`, `build_image` → `docker_ops.py`
  - `docker_exec`, `docker_cp_from`, `stop_container`, `_write_run_log` → `docker_ops.py`
  - `block_external_web`, `WEB_BLOCKLIST_HOSTS` (the shared subset) → `docker_ops.py`
  - `StatusPoller`, `_format_thinking_action` → `status_poller.py`
  - `collect_thinking_jsonls` → `thinking_collector.py`
  - `CheckResult`, `TaskResult`, `_expand_task_ids`, `agent_results_dir`,
    `append_grades_csv`, `snapshot_submission`, `_print_failure_tail` → `rubric.py`
  - the three skill-channel constants and templates → `skills.py`
- [ ] koog-bench/scripts/eval.py keeps everything else, but now imports from
  `agentskillsbench` for the moved pieces. Add `sys.path.insert(0, repo_root)`
  at the top so the import works regardless of cwd.
- [ ] **Checkpoint**: `tests/regression.sh` passes on koog. (Spring isn't
  touched yet; it keeps working from its own copy.)

### Stage 2 — Extract the framework-specific surface as `KoogAdapter` (1 day)

This is the conceptually hard step.

- [ ] Define the `FrameworkAdapter` protocol in `agentskillsbench/adapter.py`.
- [ ] In koog-bench/scripts/eval.py, refactor the per-framework code into a
  `KoogAdapter(FrameworkAdapter)` class:
  - `_write_sanitized_settings` → `KoogAdapter.populate_agent_workspace`
  - `_gradle` + the rubric kind dispatch → `KoogAdapter.run_check`
  - `build_sanity_check` → `KoogAdapter.build_sanity_check_command`
  - `copy_submission_back` + `clean_task_build_dir` →
    `KoogAdapter.populate_grader_workspace`
- [ ] Move the shared `run_one_task` orchestration logic into
  `agentskillsbench/runner.py`, parameterised by the adapter.
- [ ] Move `main()` + argparse to `agentskillsbench/cli.py`. The argparse
  spec lives in core; the adapter exposes a `register_extra_args(parser)` hook
  for framework-specific flags (currently none for koog).
- [ ] koog-bench/scripts/eval.py shrinks to its target ~80 lines:
  ```python
  from agentskillsbench import cli
  from agentskillsbench.adapter import FrameworkAdapter
  class KoogAdapter(FrameworkAdapter):
      name = "koog"
      ...
  if __name__ == "__main__":
      sys.exit(cli.main(KoogAdapter()))
  ```
- [ ] **Checkpoint**: `tests/regression.sh` still passes on koog.

### Stage 3 — Migrate spring-ai-bench to the core (½ day)

- [ ] Replace spring-ai-bench/scripts/eval.py with a `SpringAiAdapter` that
  implements the protocol. Differences from koog encoded in:
  - `populate_agent_workspace` regenerates root `pom.xml` with the
    `<modules>` regex.
  - `populate_grader_workspace` copies the real repo into a fresh tree
    rather than mutating the real repo.
  - `run_check` dispatches `kind == "maven"` to `mvn -f pom.xml -Psubmission …`.
  - `extra_blocklist_hosts = ("packages.spring.io",)`.
  - `memory_limit = "5g"`, `build_timeout_sec = 900`.
- [ ] **Fix while we're here** (cheap):
  1. Drop `task.meta.yaml` from `populate_agent_workspace`. Move it
     to the grader-only ship list. (Or rename to `_meta.yaml` to make
     "graders only" obvious by convention.)
  2. Restrict `--spring-ai-root` bind-mount to `role == "grader"`.
     If the agent phase needs the parent POM to even compile its
     own stub, vendor a minimal parent POM stub into the agent workspace
     instead.
- [ ] Backport the koog-only knobs by registering them in the shared
  argparse. They become available to spring "for free":
  - `--reasoning low|medium|high`
  - `--no-skill-hint`
  - `--with-docs PATH`
  - `--web-allow-from-skill`
  - `--new-instruction`
  Spring's existing tasks don't have `instruction_new.md`, so
  `--new-instruction` raises a clear error like "this task has no
  alternative instruction variant" rather than silently doing nothing.
- [ ] **Checkpoint**: `tests/regression.sh` passes on spring. Two regression
  runs:
  1. Default flags (matches the pre-unify behaviour exactly).
  2. With the leak-fixes applied (the rubric output may now differ because
     `task.meta.yaml` is gone from the agent workspace — but `--skip-agent`
     runs only re-score the existing submission, so they should be identical
     to before). If they differ, the leak was load-bearing for the scoring —
     bad sign, investigate.

### Stage 4 — LangGraph (½ day, optional for thesis)

Same shape as Stage 3. LangGraph's adapter is smaller because there's no
sanitised root POM/settings regeneration — Python projects just have a
`requirements.txt` and `solution.py`. If we run out of time, this stage
gets deferred and the thesis says "the LangGraph bench is a v0 that the
unified harness can absorb in future work."

### Stage 5 — Cleanup (½ day)

- [ ] Delete the now-unused `tests/golden/` if everything passes. Or keep them
  as `tests/regression/` for future-you. (Recommend: keep.)
- [ ] Update each bench's README to point at the shared harness.
- [ ] Update `Thesis/05-bench-plan.md` to reflect the post-unify reality:
  the file tree shown in §5.5 is now identical across frameworks except for
  the adapter row.
- [ ] Run a full end-to-end agent run on one task per framework
  (`--with-skill skills/koog`, `--with-skill skills/spring-ai`, …) to confirm
  the live path still works. This is the only step that burns tokens, and
  we only do it once at the very end.

---

## "If it's going badly" escape hatches

After each stage there's a clean revert point:

- After Stage 0: refactor never started. Trivial.
- After Stage 1: koog-bench still works through the original eval.py, just
  with some imports rerouted. Revert by `git revert` of the stage.
- After Stage 2: if KoogAdapter doesn't replicate behaviour, revert and ship
  three-script version. The thesis chapter can still describe the unified
  design as "what we designed but did not complete in time" — that's fine
  for a master's thesis as long as we're honest.
- After Stage 3: if spring migration is shaky, leave it on the three-script
  version. Koog is the primary contribution; spring/langgraph are
  generalisation evidence and can sit in the chapter as "out of scope for
  the unified harness."

Hard constraint: **do not touch `results/` directories.** Existing results
are evidence and must stay frozen.

---

## Open questions (decide before starting)

- [ ] Package name `agentskillsbench/` vs something shorter like `bench/` ?
  Recommend `agentskillsbench/` — matches the thesis name; importable as
  `import agentskillsbench`.
- [ ] Single Dockerfile or one per framework? Currently one per framework,
  which is correct — JDK images are very different from python-slim. Keep
  per-framework Dockerfiles; the adapter exposes which one to build.
- [ ] Should the `AGENTS` registry move into the adapter (so frameworks
  could in principle support different agent sets) or stay in core
  (all frameworks share the same three agents)? Recommend: stay in core.
  The three agents are framework-agnostic; if a future framework needs a
  different agent, we add it once globally.
- [ ] Where do skill folders live after unification? Currently `koog-bench/`
  doesn't ship skills — they live at repo root in `skills/`,
  `koog-claude-skill/`, etc. Keep them where they are; `--with-skill PATH`
  is already path-based.

---

## What gets into the thesis

A short subsection in §5.5 (Evaluation Pipeline):

> The harness is implemented as a Python package `agentskillsbench/` together
> with a thin per-framework adapter. The adapter implements six methods:
> file selection for the agent workspace, file selection for the grader
> workspace, the rubric `kind` dispatch, the build-sanity-check command,
> the cache mount, and an extra-blocklist-hosts tuple. All other behaviour —
> two-phase Docker, three-channel skill injection, status polling, JSONL
> collection, grades.csv accumulation, and the `--no-web` blocklist — is
> shared. The current repository ships adapters for Koog, Spring AI, and
> LangGraph; new frameworks are added by implementing the adapter.

This is honest: the harness *is* generalisable, and the per-framework
surface is small.

If the LangGraph migration doesn't make it, the same paragraph drops one
adapter and adds one sentence about LangGraph being a partial migration
left for future work.