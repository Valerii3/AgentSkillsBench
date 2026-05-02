# Task 12 — OpenTelemetry Observability Agent

## Objective

Make a Koog agent observable via OpenTelemetry. The tests inject a `SpanExporter`
and assert that running the agent produces traced spans which carry the expected
service identity and a benchmark-specific resource attribute. The agent must continue
to behave normally — it makes one mocked LLM call and returns the assistant answer
unchanged.

You are expected to find the right Koog feature and its configuration surface from
the documentation rather than infer it from this file.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task12/Agent.kt` exposing exactly:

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

`installExtraFeatures` must be invoked inside the agent builder so the harness can
attach its own observers (testing feature, event handler).

## Behavioral requirements

The grader verifies the following observable behavior — *how* you achieve it is up
to you, but the obvious path is Koog's first-party OpenTelemetry feature. Hard-coded
or hand-rolled tracing will not satisfy the structural checks.

1. **Spans reach the supplied exporter.** The `spanExporter` argument is the *only*
   destination the tests inspect. Constructing your own OTLP / logging / Jaeger
   exporter will not be observed, and replacing the supplied one will fail the
   grading.

2. **Service identity is set to specific values** (the grader matches them
   verbatim on the exported spans' resource attributes):

   | resource attribute | required value |
   |---|---|
   | `service.name` | `koog-bench-observability` |
   | `service.version` | `1.0.0` |

3. **One additional resource attribute is set on every exported span:**

   | resource attribute | required value |
   |---|---|
   | `benchmark.task` | `12-opentelemetry-observability` |

4. **The agent still runs end-to-end.** It performs a single mocked LLM call (the
   tests use `getMockExecutor`) and returns the assistant's text response as a
   `String`. Use any concrete model value such as `OpenAIModels.Chat.GPT4oMini`.
   No real provider is contacted.

## Reference

- Koog docs: <https://docs.koog.ai/features/open-telemetry/> — the configuration
  block exposes methods for service identity, resource attributes, span exporters,
  span processors, samplers, and more. You will need a small subset.

## Acceptance criteria

`./gradlew :tasks:12-opentelemetry-observability:submissionTest` must pass:

- The exporter receives at least one span from the agent run.
- At least one exported span's resource carries all three attributes listed above.
- `agent.run(...)` returns the mocked assistant answer unchanged.

## Forbidden

- Replacing the provided `spanExporter` with a self-constructed exporter
  (OTLP, logging, Jaeger, no-op, etc.). The argument is the only legitimate sink.
- Manually emitting spans via raw OpenTelemetry SDK calls instead of letting Koog
  produce them through its feature pipeline.
- File, network, or stdin I/O.
- Returning a hardcoded answer without invoking the agent's mocked LLM call.
