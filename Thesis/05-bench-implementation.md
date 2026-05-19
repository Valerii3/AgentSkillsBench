# AgentSkillsBench — technical implementation

This document describes how the evaluation pipeline is implemented after
the unification. It is the source-of-truth for the thesis chapter on the
benchmark (Section 5). Each section maps roughly to a paragraph or
subsection in the chapter.

Everything below reflects the post-unify state on the `refactor` branch.
Pre-unify behaviour is mentioned only where the refactor changed something
worth flagging.

---

## 1. Architecture: one harness, three adapters

The benchmark is implemented as a Python package `bench/` at the repository
root plus three thin per-framework adapters:

```
AgentSkillsBench/
├── bench/                            # shared evaluation core
│   ├── adapter.py                    # FrameworkAdapter ABC
│   ├── agents.py                     # AgentSpec + AGENTS registry
│   ├── cli.py                        # argparse + main() + sweep loop
│   ├── docker_ops.py                 # container lifecycle + /etc/hosts blackhole
│   ├── rubric.py                     # CheckResult/TaskResult, run_rubric,
│   │                                   grades.csv, submission snapshot
│   ├── runner.py                     # run_one_task — two-phase orchestration
│   ├── skills.py                     # three-channel injection templates
│   ├── status_poller.py              # live "what is the agent doing" tail
│   ├── thinking_collector.py         # JSONL session capture
│   └── workspace.py                  # _ignore_dirty filter, channel-1 copies
│
├── koog-bench/scripts/eval.py        # KoogAdapter   (Kotlin, Gradle)
├── spring-ai-bench/scripts/eval.py   # SpringAiAdapter (Java, Maven)
└── langgraph-bench/scripts/eval.py   # LangGraphAdapter (Python, pytest)
```

Each per-framework `scripts/eval.py` is ~250–280 lines: an adapter class
implementing eight abstract methods, plus an entry point that calls
`bench.cli.main(<Adapter>())`. All orchestration logic — Docker, skill
injection, rubric running, JSONL collection, CSV writing — is shared.

Adding a fourth framework means writing one ~250-line adapter, no changes
to the core.

### The FrameworkAdapter protocol

[bench/adapter.py](../bench/adapter.py) defines the surface every adapter
must implement. Eight abstract methods + ~12 class-level fields:

```python
class FrameworkAdapter(ABC):
    # --- identity / paths ---
    name: str                                  # "koog" / "spring-ai" / "langgraph"
    repo_root: Path                            # path to the bench dir
    image_tag: str                             # docker image tag
    dockerfile: Path
    docker_context: Path
    workspace_path: str                        # container path of the bind mount

    # --- runtime knobs ---
    memory_limit: str = "4g"
    build_timeout_sec: int = 600
    cache_mount: tuple[Path, str] | None = None  # (host_dir, container_path)
    extra_blocklist_hosts: tuple[str, ...] = ()
    instruction_filename_default: str = "instruction.md"
    rubric_kinds: frozenset[str] = frozenset()

    # --- abstract methods ---
    def required_task_files(self) -> tuple[str, ...]
    def instruction_template(self) -> str
    def populate_agent_workspace(workspace, task_id, task_src, instruction_filename)
    def stage_grader_mount(task_id, agent_workspace) -> Path
    def build_sanity_check(cid, task_id, log_dir) -> bool
    def run_check(cid, task_id, kind, command, log_path) -> CompletedProcess
    def submission_root_in_repo(task_id) -> Path
    def solution_root_in_repo(task_id) -> Path

    # --- optional hooks (defaults provided) ---
    def prepare_grader_env(cid, task_id, log_dir) -> bool   # langgraph: pip install
    def clean_before_grading(task_id)                       # koog: wipe build/
    def cleanup_grader_mount(grader_mount)                  # spring/langgraph: rmtree
    def snapshot_candidate_source(task_id, agent_workspace) # extensibility hook
    def register_extra_args(parser)                         # framework CLI flags
```

---

## 2. Task structure

Every task, regardless of framework, is a directory under `tasks/`:

```
tasks/<task-id>/
├── instruction.md            # the only file the agent reads (mandatory)
├── instruction_new.md        # optional alternative variant for --new-instruction
├── rubric.yaml               # weighted check list (mandatory)
├── solution/ or solution.py  # hidden golden reference (sanity-checks the harness)
├── tests/                    # hidden test suite (graded)
├── submission/               # candidate-generated code lands here
└── <build config>            # build.gradle.kts | pom.xml | requirements.txt
```

The agent sees ONLY `instruction.md` (renamed from whichever variant the
user picked) plus a minimal scaffold that varies by framework. It NEVER
sees `tests/`, `solution/`, or grader metadata like `task.meta.yaml`.

### Per-framework specifics

| | koog-bench | spring-ai-bench | langgraph-bench |
| --- | --- | --- | --- |
| Build config | `build.gradle.kts` | `pom.xml` | `requirements.txt` |
| Submission shape | tree of files | single `Solution.java` | single `solution.py` |
| Submission path | `submission/src/main/kotlin/…/*.kt` | `submission/src/main/java/com/example/solution/Solution.java` | `submission/solution.py` (new subfolder) |
| Solution path | `solution/src/main/kotlin/…/*.kt` | `solution/Solution.java` | `solution.py` (at task root) |
| Test file | `tests/src/test/kotlin/…/*Test.kt` | `tests/src/test/java/…/*Test.java` | `tests/test_task.py` |
| Rubric kinds | `gradle`, `structural` | `maven`, `structural` | `pytest`, `structural` |
| Tasks | 16 | 5 | 5 |

### The required entry-point contract

Every task's `instruction.md` mandates an exact function signature so the
hidden test harness can inject a mock LLM executor without prescribing the
candidate's internal implementation. For koog task 01, the contract is:

```kotlin
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

The `executor` parameter is what makes mocked-LLM grading possible. The
`installExtraFeatures` parameter lets the harness inject its event handler
into the agent's `install` block. Spring tasks have a similar contract via a
public static method on the candidate's `Solution` class; LangGraph tasks
require a `solution.py` module exposing a `build_graph()` function.

### Rubric format

```yaml
total_points: 10
checks:
  - id: compiles
    points: 2
    kind: gradle                                # framework dispatcher
    command: ":tasks:01-payment-status:compileSubmissionKotlin"
  - id: tool_registered
    points: 2
    kind: structural                            # shared kind (ripgrep)
    grep_pattern: "ToolRegistry"
    grep_dir: "tasks/01-payment-status/submission/src"
  - id: happy_path_known_id
    points: 4
    kind: gradle
    command: ":tasks:01-payment-status:submissionTest --tests *known_id*"
```

Three kinds total:

- `structural`: cheapest, runs a ripgrep pattern against the submission
  directory. Catches hallucinated APIs (e.g. an agent that never imports
  `ToolRegistry`) without invoking the build tool. Handled by the shared
  core, not the adapter.
- `gradle` | `maven` | `pytest`: dispatched to the adapter's `run_check()`,
  which invokes the framework's build tool with the rubric's `command:`
  string passed through verbatim.

Each check carries a `points` value; the task's score is the sum of points
from passing checks. Failing one check costs only its points, never the
whole task.

---

## 3. The agent's environment

When the agent CLI starts, its container has exactly this view of the
filesystem.

### What the koog agent sees (task `01-payment-status`)

```
/workspace/koog-bench/                          ← bind-mounted from a sanitised workspace
├── settings.gradle.kts                         ← regenerated: only :harness + this task
├── build.gradle.kts                            ← root build, copied verbatim
├── gradle.properties
├── buildSrc/                                   ← Gradle plugin code
├── harness/
│   └── src/main/kotlin/koogbench/
│       └── BenchHarness.kt                     ← TraceRecorder helper used by tests
├── tasks/01-payment-status/
│   ├── instruction.md                          ← the spec
│   ├── build.gradle.kts                        ← per-task build
│   └── submission/
│       ├── .gitkeep
│       └── src/main/kotlin/                    ← empty, agent writes here
└── .skill/koog/                                ← channel 1, IFF --with-skill
    ├── SKILL.md
    └── references/

/home/dev/.claude/skills/koog/                  ← channel 2 bind-mount (claude-code)
/home/dev/.agents/skills/koog/                  ← channel 2 bind-mount (codex)
```

What's **not** there: `tests/`, `solution/`, sibling tasks (`02-switch/`,
etc.), `bench.config.yaml`, `results/`, eval scripts, the
`tasks/01-payment-status/build/` directory from previous runs.

### What the spring agent sees (task `01-simple-vector-store`)

```
/workspace/spring-ai-bench/
├── pom.xml                                     ← regenerated: <modules> rewritten
└── tasks/01-simple-vector-store/
    ├── instruction.md
    ├── pom.xml                                 ← task-level POM
    └── submission/src/main/java/com/example/solution/
        └── Solution.java                       ← pre-written empty stub
```

Crucially, `task.meta.yaml` is **not** shipped after the post-unify leak
fix. The pre-unify version included it; it leaked `source_path`
(`spring-ai/spring-ai-vector-store/src/test/java/.../SimpleVectorStoreTests.java`)
and the concepts list — both of which are graders' notes that should not
inform the agent.

### What the langgraph agent sees (task `01-basic-chatbot`)

```
/workspace/langgraph-bench/
└── tasks/01-basic-chatbot/
    ├── instruction.md
    ├── requirements.txt                        ← pinned langgraph version
    └── solution.py                             ← empty stub
```

Same leak fix applied: `task.meta.yaml` (with `seed_path:
get-started/2-add-tools.md` pointing at the upstream LangGraph tutorial) is
no longer shipped.

### How the sanitised workspace is built

The runner calls `_make_workspace(repo_root, task_id)` to create a fresh
empty directory under `<repo>/.eval-workspaces/<task>-<unix-ts>/`, then
hands it to `adapter.populate_agent_workspace(workspace, task_id, …)`. Each
adapter populates the workspace differently:

- **KoogAdapter**: regenerates `settings.gradle.kts` from a template
  ([koog-bench/scripts/eval.py:50–78](../koog-bench/scripts/eval.py)), copies
  `build.gradle.kts`, `gradle.properties`, `buildSrc/`, `harness/` via
  `shutil.copytree(..., ignore=ignore_dirty)`, then copies only the
  current task's `instruction.md` and `build.gradle.kts`. Creates an empty
  `submission/src/main/kotlin/` directory.
- **SpringAiAdapter**: writes a sanitised root `pom.xml` (regex-rewrites
  `<modules>` to a single-task module), copies only `instruction.md` and
  the task's `pom.xml`, pre-writes a stub `Solution.java`.
- **LangGraphAdapter**: creates `tasks/<id>/`, copies `instruction.md` and
  `requirements.txt`, writes a stub `solution.py`.

The shared `ignore_dirty` filter excludes build artefacts (`build/`,
`target/`, `__pycache__/`, `.gradle/`, `.idea/`, `.eval-workspaces/`, etc.)
so stale outputs from previous runs never bleed into a new workspace.

---

## 4. Three-channel skill injection

Passing `--with-skill PATH` activates up to three independent delivery
channels for the same skill folder. All three default ON; `--no-skill-hint`
disables channels 1 and 3 so we can isolate channel 2.

### Channel 1 — workspace copy

[bench/workspace.py:36–42](../bench/workspace.py): after the adapter
populates the workspace, the runner calls `copy_skill_into_workspace(workspace, skill_src)`
which does `shutil.copytree(skill_src, workspace/.skill/<name>/, ignore=ignore_dirty)`.

The agent sees the skill at `/workspace/<bench>/.skill/<skill-name>/SKILL.md`.
Visible to `ls`, `find`, ripgrep — any filesystem tool.

### Channel 2 — native auto-discovery bind-mount

[bench/docker_ops.py:103–106](../bench/docker_ops.py): when starting the
agent container, if `agent.skill_install_path` is non-empty, the harness
adds `-v <host-skill>:<install-path>/<name>:ro` to the docker run command.

| Agent | `skill_install_path` |
| --- | --- |
| claude-code | `/home/dev/.claude/skills` |
| codex | `/home/dev/.agents/skills` |
| mini-swe-agent | (empty — no auto-discovery; channel 2 disabled) |

The CLIs scan these paths on startup and load any `SKILL.md` whose YAML
frontmatter `description:` matches the task semantics. This is the
"intelligent" channel: the agent's own matcher decides whether to load.

### Channel 3 — prompt hint

[bench/skills.py:22–28](../bench/skills.py): a `SKILL_HINT_TEMPLATE`
string is appended to the instruction prefix at run time:

```
- Reference documentation for the framework is bundled at
  /workspace/<bench>/.skill/<name>/SKILL.md (with deeper references under
  .../<name>/references/). Read it before coding.
```

Channel 3 points at channel 1 (the workspace path). It's a hard-coded
pointer that bypasses channel 2's auto-discovery matcher entirely.

### The experimental design

| Flag combination | Channel 1 | Channel 2 | Channel 3 | What it isolates |
| --- | --- | --- | --- | --- |
| (no `--with-skill`) | — | — | — | No-skill baseline |
| `--with-skill` | ✅ | ✅ | ✅ | Maximum-signal skill condition |
| `--with-skill --no-skill-hint` | — | ✅ | — | Pure auto-discovery test |

The third row is a real methodological contribution: it isolates whether
the agent's CLI matcher loads the skill on its own, separate from the
prompt or workspace tree advertising it.

### Plain docs (separate fourth channel)

`--with-docs PATH` is a related but simpler mechanism:
[bench/workspace.py:45–53](../bench/workspace.py) copies the folder to
`<workspace>/<docs-name>/` and the runner appends a different prompt hint
(`DOCS_HINT_TEMPLATE`). No SKILL.md required, no auto-discovery bind-mount,
no CLI hook — purely "read these docs."

Use case: comparison cell between the no-skill baseline and a full skill,
controlling for the *content* (docs only) vs. the *integration*
(SKILL.md + auto-discovery).

---

## 5. Egress control

Even without a skill, an unrestricted agent can `git clone` the
framework's source repo or `curl` JARs from package mirrors and
reverse-engineer the API. To make the no-skills baseline honest, the
harness can blackhole the relevant hostnames inside the agent container's
`/etc/hosts`.

### The flags

| Flag | Effect on agent container |
| --- | --- |
| (none) | Full egress. Default for legacy compatibility but not recommended for measurement. |
| `--no-web` | Blackhole the shared blocklist + adapter's `extra_blocklist_hosts`. Prompt explicitly tells the agent it has no external access. |
| `--web-allow-from-skill` | Same blackhole as `--no-web`, but the prompt grants discretion: the agent MAY follow URLs explicitly named in the skill text or task instruction. Useful when a skill references specific doc URLs you want to permit. |

The two are mutually exclusive ([bench/cli.py:118–120](../bench/cli.py)).

### What's in the blocklist

Shared base ([bench/docker_ops.py:135–153](../bench/docker_ops.py)):

```
github.com, www.github.com, gist.github.com,
raw.githubusercontent.com, codeload.github.com,
objects.githubusercontent.com,
gitlab.com, www.gitlab.com,
bitbucket.org, codeberg.org, gitee.com, sourceforge.net,
repo1.maven.org, repo.maven.apache.org,
jcenter.bintray.com, jitpack.io
```

Framework-specific additions:

| Adapter | Extra hosts |
| --- | --- |
| KoogAdapter | `packages.jetbrains.team` |
| SpringAiAdapter | `packages.spring.io` |
| LangGraphAdapter | `pypi.org`, `files.pythonhosted.org` |

### What's NOT blocked

- `api.anthropic.com`, `api.openai.com` — the agent CLI keeps working.
- Hostnames not yet in our list (e.g. `repo.spring.io`, custom mirrors).
  This is a threat-to-validity worth flagging in the chapter.

### How it's enforced

[bench/docker_ops.py:163–180](../bench/docker_ops.py): the blocklist is
written into the agent container's `/etc/hosts` as root before the agent
CLI starts. The unprivileged `dev` user the agent runs under can't revert
it. The grader container is never blocked — it freely downloads
dependencies during compilation.

---

## 6. The full pipeline (one task)

`bench.runner.run_one_task(task_id, agent, adapter, args)` orchestrates
every task through two phases. The diagram:

```
┌─────────────────────── Agent phase ────────────────────────┐
│                                                             │
│  1. validate_task        (adapter checks required files)    │
│  2. make sanitised workspace                                │
│  3. populate_agent_workspace  (adapter ships files)         │
│  4. copy skill into .skill/<name>/   (channel 1 if enabled) │
│  5. copy docs into <name>/   (--with-docs)                  │
│  6. start agent container                                   │
│     - bind workspace at /workspace/<bench>/                 │
│     - bind skill at ~/.claude/skills/ or ~/.agents/skills/  │
│       (channel 2)                                           │
│     - forward ANTHROPIC_*, OPENAI_*, etc. env vars          │
│     - --cpus 2 --memory <adapter.memory_limit>              │
│  7. block_external_web (if --no-web or --web-allow-from-skill)
│  8. instruction = INSTRUCTION_TEMPLATE.format(…)            │
│     - includes channel-3 skill hint                         │
│     - includes docs hint (--with-docs)                      │
│     - includes network hint                                 │
│  9. docker exec → agent CLI                                 │
│     - bg StatusPoller streams "what is the agent doing"     │
│     - tee stdout to /tmp/<agent>.out                        │
│ 10. collect_thinking_jsonls    (copy session JSONLs out)    │
│ 11. stop agent container (unless --keep-container)          │
│                                                             │
└─────────────────────────────────────────────────────────────┘
                            │
                            ▼
┌────────────────────── Grader phase ────────────────────────┐
│                                                             │
│ 12. stage_grader_mount  (adapter persists submission,       │
│      builds grader mount)                                   │
│       koog:      copies submission back to real repo,       │
│                  returns REPO_ROOT                          │
│       spring:    persists Solution.java to real repo,       │
│                  builds fresh grader workspace              │
│       langgraph: persists solution.py to repo/submission/,  │
│                  builds fresh grader workspace with         │
│                  candidate overlaid on solution.py          │
│ 13. clean_before_grading  (koog: wipe tasks/<id>/build/)    │
│ 14. start grader container                                  │
│     - bind grader_mount at /workspace/<bench>/              │
│     - bind dep cache mount (~/.gradle, ~/.m2, ~/.cache/pip) │
│     - no API key forwarding (grader doesn't talk to LLMs)   │
│ 15. prepare_grader_env  (langgraph: pip install -r reqs)    │
│ 16. build_sanity_check  (compile-only check)                │
│ 17. run_rubric          (one check at a time, log per file) │
│ 18. stop grader container                                   │
│ 19. cleanup_grader_mount  (spring/langgraph: rmtree)        │
│                                                             │
└─────────────────────────────────────────────────────────────┘
                            │
                            ▼
┌──────────────────── Result emission ───────────────────────┐
│                                                             │
│ 20. write_rubric_json         (per-task JSON)               │
│ 21. snapshot_submission       (copy tree + diff vs golden)  │
│ 22. append_grades_csv         (one row in _reports/)        │
│                                                             │
└─────────────────────────────────────────────────────────────┘
```

Each task spins up two containers (agent + grader); each task's grader
container is fresh so Gradle/Maven/pip daemon state never bleeds between
tasks. Within a single task's grader, however, multiple build invocations
(sanity check + rubric checks) share a warm daemon — saves 30–60 s per
task.

---

## 7. Mocked-LLM grading

The behavioural rubric checks (`kind: gradle` etc.) execute hidden tests
that invoke the agent's `buildAgent`-style entry point with a **mocked**
LLM executor. The mock returns canned tool-call sequences and answer
strings; the candidate's actual tools are still dispatched (the mock just
prevents real LLM API calls during grading).

### Koog: `getMockExecutor`

[koog-bench/tasks/01-payment-status/tests/.../PaymentStatusAgentTest.kt](../koog-bench/tasks/01-payment-status/tests/src/test/kotlin/koogbench/task01/PaymentStatusAgentTest.kt):

```kotlin
private object ShadowPaymentStatusTool : SimpleTool<…>(
    name = "payment_status",       // ← same name as candidate's tool
    description = "shadow",
    argsSerializer = Args.serializer(),
) { override suspend fun execute(args: Args): String = error("never runs") }

class PaymentStatusAgentTest {
    @Test
    fun `known_id calls payment_status and returns Paid`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowPaymentStatusTool, Args("T1001"))
                .onRequestContains("T1001")
            mockLLMAnswer("Paid").asDefaultResponse
        }
        val agent = buildAgent(mock) {        // ← candidate's entry point
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("What's the status of T1001?")
        assertTrue(recorder.called("payment_status"))
        assertContains(result, "Paid")
    }
}
```

The "shadow tool" is a fake tool definition with the same *name* and Args
schema as the candidate's tool. The mock executor's call site (`mockLLMToolCall(...)`)
is enough to emit a valid `Message.Tool.Call` to the agent; the agent's
`ToolRegistry` then dispatches by name to the candidate's actual
implementation. This way the test exercises the candidate's tool logic
without ever calling a real LLM.

Spring AI and LangGraph use analogous mocking strategies:

- **Spring AI**: tests pass a stubbed `ChatModel` / `ChatClient` to the
  candidate's `Solution`; the stub returns canned responses.
- **LangGraph**: tests construct a fake LLM by replacing the model node
  with a deterministic callable.

In all three cases, grading is **deterministic**: every variance in
`results/<agent>/<task>.rubric.json` across runs comes from the
candidate's generation, never from the mock.

### Why mocked-LLM is the right design

1. **Cost.** Behavioural tests can be re-run thousands of times for free.
2. **Determinism.** Cross-run variance is purely the candidate's, not the
   grader's.
3. **Scope.** The mock collapses prompt-engineering variance into a
   single condition — we measure framework-API correctness, not prompt
   craft. This is exactly the variable we want to study.

The trade-off (a candidate could "cheat" by special-casing the harness)
is mitigated by varied inputs, partial-match assertions, and side-effect
recording. None of the agents we've evaluated have exhibited this kind of
gaming.

---

## 8. Result artifacts

Every run writes a fixed directory structure under
`<bench>/results/<agent>[/<run-label>]/`. The optional `<run-label>`
segregates runs with different configurations (e.g. with vs without skill)
so they don't overwrite each other.

```
<bench>/results/<agent>/<run-label>/
├── <task-id>.rubric.json              ← per-task structured grade
├── <task-id>/
│   ├── build_check.log                ← compile-only sanity check output
│   ├── pip_install.log                ← (langgraph only) pip install output
│   ├── compiles.log                   ← one .log per rubric check
│   ├── happy_path_known_id.log
│   ├── edge_case_unknown_id.log
│   ├── (etc., one .log per check.id)
│   ├── claude.log | codex.log | mini.log    ← full agent CLI transcript
│   ├── claude_thinking/               ← session JSONLs (Claude)
│   │   └── tmp_claude.out.jsonl
│   ├── codex_thinking/                ← session JSONLs (codex)
│   │   └── home_dev_.codex_sessions_…rollout-….jsonl
│   ├── mini_thinking/                 ← trajectory + stdout (mini)
│   │   ├── mini-trajectory.json
│   │   └── mini.out
│   ├── submission/                    ← snapshot of agent's code
│   │   └── src/main/kotlin/…/*.kt
│   └── diff_vs_solution.diff          ← unified diff vs golden
└── _reports/
    └── grades.csv                     ← cumulative log: one row per run
```

### `<task-id>.rubric.json`

Structured per-task result. Example
([koog-bench/results/codex/ss/01-payment-status.rubric.json](../koog-bench/results/codex/ss/01-payment-status.rubric.json)):

```json
{
  "task": "01-payment-status",
  "agent": "codex",
  "status": "ok",
  "earned_points": 2,
  "total_points": 10,
  "duration_sec": 155.4,
  "checks": [
    { "id": "compiles",             "points": 2, "passed": true,  "detail": "" },
    { "id": "tool_registered",      "points": 2, "passed": false, "detail": "pattern=ToolRegistry" },
    { "id": "happy_path_known_id",  "points": 4, "passed": false, "detail": "exit=1  (results/.../happy_path_known_id.log)" },
    { "id": "edge_case_unknown_id", "points": 2, "passed": false, "detail": "exit=1  (results/.../edge_case_unknown_id.log)" }
  ]
}
```

`status` is one of:
- `ok` — agent ran cleanly to completion.
- `agent_failed` — agent timed out or exited non-zero.
- `scored_only` — `--skip-agent` was used; the existing checked-in submission was graded.

### `_reports/grades.csv`

Append-only cumulative log. One row per `run_one_task` call. The schema
grows to include any new `check.<id>` column the rubric introduces, so
old rows stay valid as the rubric evolves.

```
timestamp_utc, agent, task, status, earned, total, percent, duration_sec,
model, small_model, check.compiles, check.tool_registered, check.happy_path_known_id, …
```

This is the file most analyses operate on.

### `submission/` and `diff_vs_solution.diff`

The submission is snapshot-copied here from the (volatile) workspace or
real repo so it's preserved even after `.eval-workspaces/` is cleaned up.
The diff is computed with `diff -ruN` against the golden in `solution/`
and saved to a file (not printed to terminal).

### Thinking JSONLs

Captured raw from the agent's session dir inside the container — one
artifact per session file. Used downstream by `analyze_tokens.py` (token
counts), `analyze_run.py` (action sequence), and `check_skill_use.py`
(did the agent actually read SKILL.md?).

---

## 9. CLI reference

All flags are defined once in [bench/cli.py](../bench/cli.py) and are
available identically across all three benches. Sourced from the
pre-unify koog-bench CLI (the most advanced).

| Flag | Description |
| --- | --- |
| `task_id …` | One or more task folder names, or the literal `all` to expand to every task in `bench.config.yaml`. |
| `--agent {claude-code, codex, mini-swe-agent}` | Coding agent to run. Default `claude-code`. |
| `--skip-agent` | Skip the agent phase; score whatever's already in `submission/`. Cost: 0 tokens. |
| `--keep-container` | Don't stop containers/workspaces at the end. For `docker exec` debugging. |
| `--no-cache-mount` | Don't mount the host dep cache (slower but fully isolated). |
| `--agent-timeout N` | Seconds to allow the agent to work on each task (default 900). |
| `--no-web` | Blackhole common code-hosting + dep-mirror domains in the agent container's `/etc/hosts`. The model API stays reachable. |
| `--web-allow-from-skill` | Same blackhole as `--no-web` but prompt grants the agent discretion to follow URLs named in the skill. Mutually exclusive with `--no-web`. |
| `--with-skill PATH` | Install a skill folder. Activates channels 1, 2, and 3 by default. |
| `--no-skill-hint` | With `--with-skill`, disable channels 1 and 3 so the test measures channel-2 auto-discovery alone. |
| `--with-docs PATH` | Copy a plain docs folder into the workspace and tell the agent where to find it. No SKILL.md required. |
| `--reasoning {low, medium, high}` | For agents with a reasoning knob (codex). Default `medium`. `low` cuts reasoning-output tokens ~3–4× per turn — biggest single cost lever. |
| `--new-instruction` | Use `instruction_new.md` instead of `instruction.md`. The chosen variant is copied into the sandbox renamed to `instruction.md`, so the agent's view is unchanged. |
| `--run-label NAME` | Segregate results under `results/<agent>/<NAME>/` instead of overwriting the default `results/<agent>/`. Each label gets its own `_reports/grades.csv`. |

### Typical command shapes

```bash
# 1. Sanity-check the current submission (no LLM tokens)
python3 koog-bench/scripts/eval.py 00-demo --skip-agent

# 2. No-skill baseline
python3 koog-bench/scripts/eval.py 01-payment-status \
    --agent claude-code --no-web --run-label baseline

# 3. With-skill condition (all three channels)
python3 koog-bench/scripts/eval.py 01-payment-status \
    --agent claude-code --no-web \
    --with-skill skills/koog --run-label skill-all-channels

# 4. Channel-2-only condition (auto-discovery alone)
python3 koog-bench/scripts/eval.py 01-payment-status \
    --agent claude-code --no-web \
    --with-skill skills/koog --no-skill-hint \
    --run-label skill-channel-2-only

# 5. Docs-only condition (no SKILL.md, just a doc dump)
python3 koog-bench/scripts/eval.py 01-payment-status \
    --agent claude-code --no-web \
    --with-docs skills/koog/references --run-label docs-only

# 6. Full sweep on a different model
ANTHROPIC_MODEL=claude-haiku-4-5-20251001 \
python3 koog-bench/scripts/eval.py all \
    --agent claude-code --no-web --run-label haiku-baseline
```

---

## 10. Helper scripts

Per-framework helper scripts live in `<bench>/scripts/` alongside
`eval.py`. They're not part of the shared core because they're more
exploratory in nature and freely change shape.

### Shared in spirit (each bench has its own copy)

| Script | What it does |
| --- | --- |
| `run_all.sh` | Loop over every task in `bench.config.yaml`, run `eval.py` on each. Roughly equivalent to `eval.py all` but useful as a shell entry point. |
| `run_task.sh` | Convenience wrapper around `eval.py <task>` with common defaults pre-set. |
| `score.py` | Aggregate `results/<agent>/_reports/grades.csv` into a leaderboard CSV across agents/labels. Filters and presents differently per bench. |

### koog-bench specific

| Script | What it does |
| --- | --- |
| [`analyze_run.py`](../koog-bench/scripts/analyze_run.py) | Walks one run's `<task>/<agent>_thinking/*.jsonl` and prints a chronological action log: tool calls, file edits, model responses. Useful for "what did the agent actually do" inspection. |
| [`analyze_tokens.py`](../koog-bench/scripts/analyze_tokens.py) | Parses JSONL session files and extracts input/output/cache-hit token counts per turn. Aggregates across tasks. Used for the cost-vs-quality plots in the results chapter. |
| [`check_golden.py`](../koog-bench/scripts/check_golden.py) | Run the rubric against the golden `solution/` directory. Every check must pass at 100% — otherwise the rubric or test harness is broken. Mandatory CI step when authoring new tasks. |
| [`check_skill_use.py`](../koog-bench/scripts/check_skill_use.py) | Scans the captured thinking JSONLs for evidence that the agent actually read `SKILL.md`. Lets us distinguish "skill was loaded but ignored" from "skill made no difference because the agent didn't read it." |
| `overnight_skill_sweep.sh` | Long-running batch script that walks the full task list × multiple skill conditions × multiple models. Generates the bulk of the results-chapter data. |
| `repro_18526/` | Self-contained reproduction case for a specific bug (issue #18526) — agent behaviour the team needed to investigate. Kept as documentation of a known quirk. |

### langgraph-bench / spring-ai-bench

Smaller scripts/ dirs because these benches are newer and haven't grown
their analysis tooling yet. They share `eval.py`, `Dockerfile`, `score.py`,
and `run_*.sh` with koog-bench by convention. As the analysis pipeline
matures, the most useful koog-only scripts (`analyze_tokens.py`,
`check_skill_use.py`) should be either generalised into `bench/` or
duplicated into the other benches.

---

## 11. Why the design is what it is

A handful of decisions deserve explicit justification for the chapter.

### Why two containers per task (agent + grader)?

So the agent never has access to grading code, sibling tasks, or stale
build artefacts. The agent's workspace contains only what it needs to
write the submission. The grader's mount has full access to tests/,
solution/, and a warm dependency cache. The two-phase split is what
makes the "no grading leakage" goal enforceable.

### Why mocked LLMs in the rubric?

Three reasons in order of importance:
1. **Determinism.** Behavioural assertions are deterministic — every
   variance comes from the candidate's generation, not the grader's
   non-determinism.
2. **Cost.** Re-grading is free, so we can iterate cheaply.
3. **Scope isolation.** Prompt engineering variance is collapsed; what
   we measure is framework-API correctness.

### Why three skill channels?

So we can disentangle "did the agent's CLI matcher decide the skill was
relevant" (channel 2) from "did we tell the agent the skill exists"
(channels 1 and 3). Without channel 2 isolation we can't tell whether
skills work because of their content or because we cheated by signposting
them.

### Why a custom pipeline and not SWE-bench / SkillsBench?

| Existing benchmark | Why it doesn't fit |
| --- | --- |
| HumanEval | Single-function generation; no framework, no agent loop. |
| SWE-bench | No notion of skills; no controlled A/B. |
| SkillsBench | Many tasks grade by inspecting final text output, not by running the produced code. Skills measured here are workflow descriptors, not framework references. |
| SWE-Skills-Bench | Auto-generated tasks and shallow tests that often grep file contents rather than exercising the code. |

None of them simultaneously: (a) require runnable framework code,
(b) support paired skill A/B on the same task, (c) grade behaviourally
without an LLM-as-judge, and (d) block the agent from `git clone`-ing the
framework's source. AgentSkillsBench is the smallest harness that
satisfies all four.

### Why the `--no-web` blackhole is a methodological contribution, not just a flag

Without it, a no-skills baseline can `git clone github.com/JetBrains/koog`
and effectively self-skill from the framework's source tree. The blackhole
makes the no-skills condition honest — meaning the with-skill vs without-skill
comparison actually measures the skill's contribution, not the
network-access asymmetry between the two conditions.

---

## 12. Open items / known limitations

- **Blocklist coverage gap.** New framework mirrors that aren't on our
  list (e.g. a hypothetical `repo.spring.io`) would silently be reachable.
  Threat-to-validity; document in the chapter.
- **`task.meta.yaml` for koog.** Koog tasks don't currently use this
  file, but if added, the post-unify adapter pattern means it would be
  shipped to the agent by default. Worth a defensive check in the future.
- **`--skip-agent` for langgraph on a never-run task** scores the golden,
  not an empty submission. Acceptable for our use case (the user knows
  whether they've run the agent), but worth flagging.
- **Per-task token / latency reporting** is currently koog-only via
  `analyze_tokens.py`. Should be generalised into `bench/` so spring +
  langgraph runs feed the same downstream analysis.
- **No automated regression tests.** We removed the golden-snapshot
  validation step from the unification plan (the user opted to skip it).
  If the harness needs further refactor, that step should be re-added.
