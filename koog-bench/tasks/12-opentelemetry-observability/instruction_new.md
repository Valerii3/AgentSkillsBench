# Task 12 - OpenTelemetry Observability Agent

## Goal

Build a Koog agent that exports its execution spans through OpenTelemetry.

The agent should run normally with the mocked executor, return the assistant
answer unchanged, and send spans to the `SpanExporter` supplied by the
benchmark.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task12/
```

Expose this function:

```kotlin
package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent.

## Task Behavior

The agent should:

- Accept a string input.
- Perform a normal mocked LLM call.
- Return the mocked assistant answer unchanged.
- Export OpenTelemetry spans to the supplied `spanExporter`.

## Required OpenTelemetry Contract

Install Koog's `OpenTelemetry` feature.

Configure the feature to use the exact exporter passed to `buildAgent`:


Configure service metadata on exported spans:

| resource attribute | required value |
| --- | --- |
| `service.name` | `koog-bench-observability` |
| `service.version` | `1.0.0` |
| `benchmark.task` | `12-opentelemetry-observability` |

The benchmark checks exported span resource attributes directly.

## Constraints

- Do not replace the provided `spanExporter`.
- Do not construct a separate exporter as the only sink.
- Do not manually fake spans outside Koog's OpenTelemetry feature.
- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task12/
```
