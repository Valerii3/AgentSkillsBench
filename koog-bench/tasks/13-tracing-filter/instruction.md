# Task 13 — Tracing Filter Agent

## Objective

Capture only LLM-call lifecycle events from the agent's internal execution trace into
a sink that the test provides, while letting the agent run normally and return the
mocked LLM answer. The agent must implement the filter itself — the test does not
configure one.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task13/Agent.kt` exposing exactly:

```kotlin
package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

`installExtraFeatures` must be invoked inside the agent builder so the harness can
attach its own observers (testing feature, event handler).

## Behavioral requirements

1. **The agent runs normally.** A single mocked LLM call is made (the tests use
   `getMockExecutor`) and the assistant's text is returned as the agent output.
   Use a concrete model value such as `OpenAIModels.Chat.GPT4oMini`.

2. **`llmTraceSink` receives both LLM call lifecycle events.** After each agent run,
   the sink must contain at least one `LLMCallStartingEvent` and one
   `LLMCallCompletedEvent` corresponding to the call that actually happened.

3. **No other event types appear in the sink.** Node, tool, agent-lifecycle, and any
   other internal trace events must be excluded. The sink must contain only LLM
   events.

You will need Koog's tracing infrastructure to receive notifications about pipeline
events, plus your own filtering layer that decides which events get appended to
`llmTraceSink`. How you split responsibility between framework wiring and your own
filter code is up to you.

## Acceptance criteria

`./gradlew :tasks:13-tracing-filter:submissionTest` must pass:

- The agent returns the mocked assistant answer unchanged.
- After a single run, `llmTraceSink` contains the LLM start and completed events.
- After a single run, `llmTraceSink` contains no events of any other type.

## Forbidden

- Bypassing the framework's tracing pipeline and pushing hand-crafted events into the
  sink directly.
- Mutating the sink from anywhere other than the trace-handling path (e.g., from the
  mocked `executor`, the agent strategy, or an event handler).
- Replacing the supplied sink with a different list (your filter must append to the
  exact `llmTraceSink` instance).
- File, network, or stdin I/O.
- Returning a hardcoded answer without invoking the agent's mocked LLM call.
