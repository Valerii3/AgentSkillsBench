# koog-bench — Handoff for the eval-pipeline agent

This document explains everything you need to wire `koog-bench` into a Docker-based
evaluation loop. Read it once before touching anything.

## What this folder is

A self-contained Gradle multi-project that ships **10 Koog coding tasks**, each with:

- `instruction.md` — the only file the candidate (Codex / Claude Code / Gemini-CLI) sees.
- `solution/` — hidden golden reference. Used to sanity-check the harness; never shown to the candidate.
- `tests/` — JUnit5 behavioral tests that drive the candidate's code with a **mocked Koog `PromptExecutor`** (`getMockExecutor` from `ai.koog:agents-test`).
- `submission/` — empty directory; the eval pipeline drops candidate-generated code here.
- `rubric.yaml` — partial-credit weights for each check.

The grading is deterministic: variance comes only from the candidate's generation, never from the harness.

## How tasks are wired

- Root `settings.gradle.kts` registers `:harness` and `:tasks:<id>` for each task.
- Each task's `build.gradle.kts` is a 3-line `plugins { id("koogbench-task") }`.
- `buildSrc/src/main/kotlin/koogbench-task.gradle.kts` is the convention plugin
  that creates 4 source sets per task:
  - `solution` — golden code (under `solution/src/main/kotlin/...`)
  - `submission` — candidate code (under `submission/src/main/kotlin/...`)
  - `goldenTest` — same `tests/` files, compiled against `solution`
  - `submissionTest` — same `tests/` files, compiled against `submission`
- Two Gradle tasks are produced per task: `goldenTest` and `submissionTest`.

Why two test source sets? Because the test imports the candidate's package directly
(e.g. `koogbench.task01.buildAgent`). Compiling the same test code against either
the golden or the submission source set lets you (a) verify the test harness is correct
by running it against the solution, and (b) grade the candidate.

## The non-negotiable contract

Every task's `instruction.md` requires the candidate to expose this entry-point:

```kotlin
fun buildAgent(
    executor: ai.koog.prompt.executor.model.PromptExecutor,
    /* ...task-specific extra args... */,
    installExtraFeatures: ai.koog.agents.core.agent.GraphAIAgent.FeatureContext.() -> Unit = {},
): ai.koog.agents.core.agent.AIAgent<...>
```

This contract is what makes mocked grading possible:
- The `executor` parameter lets the test inject a `getMockExecutor { ... }`.
- The `installExtraFeatures` parameter lets the test add an `EventHandler`
  (via `koogbench.TraceRecorder`) so it can record every tool call the agent makes.

Tasks with state (Switch, MoneyTransfer, ChatMemory) take an additional injected
parameter: the test asserts on the side effects.

## How the test harness works

Each test follows this pattern:

```kotlin
@Test
fun `known_id calls payment_status and returns Paid`() = runTest {
    val recorder = TraceRecorder()                       // 1. Setup tracer
    val mock = getMockExecutor {                          // 2. Script the mock LLM
        mockLLMToolCall(ShadowTool, ShadowTool.Args("T1001")) onRequestContains "T1001"
        mockLLMAnswer("...").asDefaultResponse
    }
    val agent = buildAgent(mock) {                        // 3. Build candidate's agent
        withTesting()
        install(EventHandler, recorder.eventHandlerConfig)
    }
    val result = agent.run("...")                         // 4. Run it
    assertTrue(recorder.called("payment_status"))         // 5. Assert behavior
    assertContains(result, "Paid")
}
```

### Shadow-tool pattern (CRUCIAL)

The mock executor needs a typed `Tool` reference to construct a valid `Message.Tool.Call`.
But we don't have a reference to the candidate's tool class — its name and code are
unknown at test-compile time. **Solution: shadow tools.**

A "shadow" tool is a `SimpleTool<Args>` defined in the test file with:
- The **same `name`** as the candidate's tool (e.g. `"payment_status"`).
- The **same `Args` schema** (matching field names + types, all `@Serializable`).
- A no-op `execute` that throws if ever called.

When the mock emits a `Message.Tool.Call(tool = "payment_status", content = "{...}")`,
Koog's runtime looks up the tool by **name** in the agent's `ToolRegistry` — finding
the *candidate's* tool — and dispatches to it. The shadow's `execute` is never reached;
it exists only so the test can use the strongly-typed `mockLLMToolCall(ShadowTool, args)` DSL.

This pattern handles every task in the suite. For tools generated reflectively from
`@Tool fun foo(a: Float, b: Float)`, the shadow's `Args` data class must mirror the
parameter list exactly (`data class Args(val a: Float, val b: Float)`).

## Eval pipeline integration

```bash
# 1. (one-off) make sure golden tests pass
./gradlew :tasks:01-payment-status:goldenTest

# 2. for each (agent, task) pair:
#    a. give candidate the instruction
cp tasks/01-payment-status/instruction.md /sandbox/

#    b. let the candidate generate code into /sandbox/src/main/kotlin/koogbench/task01/

#    c. copy candidate output back into the submission dir
rm -rf tasks/01-payment-status/submission/src
cp -r /sandbox/src tasks/01-payment-status/submission/

#    d. grade
./gradlew :tasks:01-payment-status:submissionTest --console=plain
```

`scripts/run_task.sh <id>` and `scripts/run_all.sh <agent-name>` automate this.
`scripts/score.py results/` aggregates rubric outputs into `leaderboard.csv`.

## What the eval-pipeline agent still needs to build

This folder gives you tasks + tests + rubrics. The pipeline you still need to build:

1. **Sandbox**: Docker image with JDK 17 + Gradle + the candidate CLI + a Koog dep cache
   (`./gradlew :harness:dependencies` once, copy `~/.gradle/caches` into the image).
2. **Candidate runner**: invokes `codex` / `claude-code` / `gemini-cli` against
   `instruction.md`, captures output (success/timeout/oversize), copies result into
   `submission/`. Document the prompt template you use.
3. **Rubric runner**: parses `rubric.yaml`, runs each Gradle command, captures pass/fail,
   emits `results/<agent>/<task-id>.rubric.json` consumed by `scripts/score.py`.
4. **N-seed loop**: repeat each (agent, task) `N` times to get a confidence interval.
   The harness is deterministic, but the candidate's generation is not, so report
   pass-rate ± std-err per task.
5. **Leaderboard renderer**: `scripts/score.py` produces a CSV; render it as a per-task
   bar chart and per-rubric-check stacked chart so you can see *what* fails (compile vs
   tool-calling vs orchestration).

## Failure modes you'll encounter

- **`compileSubmissionKotlin` fails**: candidate produced syntactically broken Kotlin or
  imported wrong packages. Score: `compiles=0`. All other gradle checks fail with
  compilation error; the structural greps still produce points.
- **Compile passes, `submissionTest` fails**: candidate has a different entry-point
  signature (e.g. forgot `installExtraFeatures` lambda). Either give them a single retry
  with a hint, or accept partial credit via the structural grep checks only.
- **Test times out**: candidate's agent loops. Set `--max-workers 1` and a `timeout` on
  Gradle invocation (e.g. via `timeout 60s ./gradlew ...`).
- **Candidate cheats by skipping tools**: their agent answers without calling any tool.
  Caught by `assertTrue(recorder.called("…"))` in the tests.

## Versions & dependencies

- Pinned in `bench.config.yaml`: `koog_version: 0.8.0`, Kotlin `2.0.21`, JDK 17.
- All Koog deps come from Maven Central (`ai.koog:koog-agents:0.8.0`,
  `ai.koog:agents-test:0.8.0`).
- No composite build; `koog-bench/` is fully portable — copy it out of this repo and
  it builds standalone.

## What's intentionally NOT here

- No CI config — your eval pipeline is the CI.
- No `gradle/wrapper/` — copy one from `koog/` root or run `gradle wrapper`.
- No examples of "almost-correct" candidate submissions for regression-testing the
  rubric. You'll want to add those once you observe real candidate failures.

## Quick reference: the 10 tasks

| #  | Folder | Skill measured |
|----|--------|----------------|
| 01 | `01-payment-status` | Single-tool wiring |
| 02 | `02-switch` | Stateful tool, `ToolSet` reflection |
| 03 | `03-tone` | Three-way routing, graph strategy |
| 04 | `04-calculator` | Parallel tool execution |
| 05 | `05-transaction-analysis` | Filter/aggregate analytics tools |
| 06 | `06-money-transfer` | Multi-tool side-effect agent (no `readln`) |
| 07 | `07-chat-memory` | Feature installation + multi-turn state |
| 08 | `08-structured-weather` | `nodeLLMRequestStructured` + polymorphic schema |
| 09 | `09-routing-via-graph` | `subgraph` composition + classification |
| 10 | `10-routing-via-agents-as-tools` | `createAgentTool` agent-as-tool pattern |

Use `cat tasks/<id>/instruction.md` for the spec, `tasks/<id>/solution/` for the
reference answer, `tasks/<id>/tests/` for the harness — that's everything.
