# koog-bench

Benchmark dataset for evaluating coding agents (Codex, Claude Code, Gemini-CLI, …) on
Kotlin tasks built with the [Koog](https://github.com/JetBrains/koog) AI-agent framework.

> Each task has a clear, self-contained objective. The candidate coding agent reads
> `tasks/<id>/instruction.md`, writes Kotlin code into `tasks/<id>/submission/`,
> and is then graded against a hidden test harness that uses Koog's mock LLM executor
> (`getMockExecutor`) to drive deterministic behavioral assertions.

## Quick layout

```
koog-bench/
├── README.md
├── ADR.md                       # design decisions (why mocked LLM, etc.)
├── bench.config.yaml            # machine-readable task registry
├── build.gradle.kts             # root build (no source)
├── settings.gradle.kts          # registers all tasks + harness as Gradle subprojects
├── gradle.properties
├── harness/                     # shared test helpers
│   ├── build.gradle.kts
│   └── src/main/kotlin/koogbench/BenchHarness.kt
├── scripts/
│   ├── run_task.sh              # run one task's tests against candidate code
│   ├── run_all.sh               # iterate, emit JSON report
│   └── score.py                 # aggregate rubric.yaml → leaderboard.csv
└── tasks/
    ├── 01-payment-status/
    │   ├── instruction.md
    │   ├── rubric.yaml
    │   ├── build.gradle.kts
    │   ├── solution/src/main/kotlin/...
    │   ├── tests/src/test/kotlin/...
    │   └── submission/          # candidate's code is copied here at eval time
    ├── 02-switch/ ...
    └── 10-routing-via-agents-as-tools/
```

## Required entry-point contract

Every task's `instruction.md` mandates a function with this signature
(or a documented variant when extra context is needed):

```kotlin
package koogbench.task

import ai.koog.agents.core.agent.AIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(executor: PromptExecutor): AIAgent<String, String>
```

Why: the test harness injects a mock `PromptExecutor`. The candidate must therefore
take it as a parameter (no hard-coded `simpleOpenAIExecutor(...)` inside the agent).

## Running a single task locally

```bash
# 1. Sanity-check the golden solution passes
./gradlew :tasks:01-payment-status:goldenTest

# 2. Place candidate output in tasks/01-payment-status/submission/
#    then grade it
./gradlew :tasks:01-payment-status:submissionTest
```

## Pipeline integration

The eval pipeline only needs to:

1. Copy `tasks/<id>/instruction.md` (and **only** `instruction.md`) into the candidate's sandbox.
2. Let the candidate produce code; sync it back into `tasks/<id>/submission/`.
3. Run `./gradlew :tasks:<id>:submissionTest` and parse the rubric.

See [`ADR.md`](./ADR.md) for the rationale behind mocked-LLM grading.

## Koog version

Pinned to `ai.koog:koog-agents:0.8.0` and `ai.koog:agents-test:0.8.0`.
