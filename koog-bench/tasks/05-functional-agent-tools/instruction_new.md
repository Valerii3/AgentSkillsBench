# Task 05 - Functional Agent: Notebook

## Goal

Build a Koog agent that manages a small in-memory notebook for the user.

The user may ask the agent to add notes, list notes, search notes, or clear the
notebook. The agent should use notebook tools for these operations and return a
natural language response.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task05/
```

Expose this API:

```kotlin
package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.FunctionalAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

class Notebook {
    fun add(note: String)
    fun list(): List<String>
    fun search(query: String): List<String>
    fun clear()
}

fun buildAgent(
    executor: PromptExecutor,
    notebook: Notebook,
    installExtraFeatures: FunctionalAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent.

## Task Behavior

The agent should:

- Accept natural language notebook-management requests from a user.
- Use tools to read or mutate the provided notebook.
- Support multiple tool calls within one agent run when the request needs more
  than one notebook operation.
- Return a short natural language answer containing the result.

Use Koog's functional agent strategy path for the agent flow. The strategy
should run the LLM/tool loop imperatively until the model returns a final
assistant message.

Do not implement this task with the graph DSL.

## Required Notebook Contract

Define a public `Notebook` class in package `koogbench.task05`.

It must support:

- `fun add(note: String)` - append a note.
- `fun list(): List<String>` - return the current notes.
- `fun search(query: String): List<String>` - return notes containing the query,
  case-insensitively.
- `fun clear()` - remove all notes.

The notebook state must live in the provided `Notebook` instance. Do not create
a separate notebook inside `buildAgent` that bypasses the injected object.

## Required Tool Contract

Expose notebook tools with these public Koog tool names:

```text
addNote
listNotes
searchNotes
clearNotes
```

The `addNote` tool must accept one string argument named:

```text
content
```

It should append that note to the provided notebook and return a short
confirmation.

The `listNotes` tool should return the current notes as text.

The `searchNotes` tool must accept one string argument named:

```text
query
```

It should return matching notes as text without mutating the notebook.

The `clearNotes` tool should clear the provided notebook and return a short
confirmation.

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task05/
```
