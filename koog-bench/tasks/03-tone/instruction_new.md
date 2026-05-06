# Task 03 - Tone Analyzer Agent

## Goal

Build a Koog agent that analyzes the tone of a short text.

The user will provide text, and the agent should decide whether the tone is
positive, negative, or neutral. The agent should use a tone-analysis tool and
return a natural language answer containing the detected tone.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task03/
```

Expose this function:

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

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent.

## Task Behavior

The agent should:

- Accept natural language text from a user.
- Decide whether the text is positive, negative, or neutral in tone.
- Call the matching tone-analysis tool.
- Return a short natural language response containing the tone.

Use a graph-based strategy for the agent flow. The strategy should include a tool-calling flow where the selected tool is executed and its result is used in the final answer.

## Required Tool Contract

Expose three tone-analysis tools with these public Koog tool names:

```text
positive_tone_analyzer
negative_tone_analyzer
neutral_tone_analyzer
```

Each tool must accept one string argument named:

```text
text
```

Each tool should return text that includes its tone:

- `positive_tone_analyzer` returns text containing `positive`.
- `negative_tone_analyzer` returns text containing `negative`.
- `neutral_tone_analyzer` returns text containing `neutral`.

For example, a valid positive-tool result is:

```text
The text has a positive tone.
```

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task03/
```
