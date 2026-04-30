# Task 03 — Tone Analyzer Agent

## Objective

Build a Koog agent with three tone-analysis tools (positive, negative, neutral). Given
a piece of text, the agent picks one of these tools and the agent's final answer is
the tool's verdict.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task03/Agent.kt` exposing:

```kotlin
package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Hard requirements:

- Define three `SimpleTool` (or `ToolSet`) tools with these EXACT `name`s:
  - **`positive_tone_analyzer`**
  - **`negative_tone_analyzer`**
  - **`neutral_tone_analyzer`**
- Each tool must accept a single `Args` field named `text: String`.
- Each tool must return a string in the form `"The text has a <tone> tone."` (where `<tone>` is `positive`, `negative`, or `neutral`).
- Use a graph-based `strategy { … }` (use `nodeLLMRequest`, `nodeExecuteTool`, `nodeLLMSendToolResult`).
- Register the tools in a `ToolRegistry` and pass it to `AIAgent`.
- Forward `installExtraFeatures` into the agent.

## Acceptance criteria

`./gradlew :tasks:03-tone:submissionTest` must pass:

- For positive text → agent calls `positive_tone_analyzer` and returns a string containing `positive`.
- For negative text → agent calls `negative_tone_analyzer` and returns a string containing `negative`.
- For neutral text → agent calls `neutral_tone_analyzer` and returns a string containing `neutral`.

## Forbidden

- Calling a real LLM inside the tool implementations.
- Stdin / file I/O.
