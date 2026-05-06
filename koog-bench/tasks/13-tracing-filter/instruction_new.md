# Task 13 - Tracing Filter Agent

## Goal

Build a Koog agent that records only LLM-call trace events into a provided sink.

The agent should run normally with the mocked executor, return the assistant
answer unchanged, and append only LLM start/completion events to the supplied
`llmTraceSink`.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task13/
```

Expose this function:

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

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent.
## Task Behavior

The agent should:

- Accept a string input.
- Perform a normal mocked LLM call.
- Return the mocked assistant answer unchanged.
- Capture LLM call lifecycle trace events.
- Append only those LLM events to the exact `llmTraceSink` instance.

## Required Tracing Contract

Install Koog's `Tracing` feature and filter trace messages so the sink receives only llm call starting event and when its completed.

The sink must not receive node execution events or other non-LLM trace event
types.

## Constraints

- Do not replace the provided `llmTraceSink`.
- Do not append hand-crafted fake events outside the tracing path.
- Do not append node/tool/agent lifecycle events to the sink.
- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task13/
```
