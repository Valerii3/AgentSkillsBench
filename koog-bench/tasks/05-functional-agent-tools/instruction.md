# Task 05 — Functional Agent: Notebook

## Objective

Build a Koog agent that manages a small in-memory notebook on the user's behalf.
The agent exposes tools that read and mutate the notebook, and the orchestration
itself must be implemented as imperative function code — not as a node-based
strategy graph. Each user turn may legitimately require multiple LLM rounds and
multiple tool calls, so your code drives the loop explicitly.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task05/Agent.kt` exposing:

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

The supplied `notebook` instance is the only legitimate backing state. Do not
create your own Notebook inside `buildAgent`.

## Tools to expose

The mocked LLM in the tests will refer to tools by these exact names:

| tool name | behavior |
|---|---|
| `addNote` | Appends a single note (the `content` argument) to the notebook and returns a short confirmation string. |
| `listNotes` | Returns all notes currently stored, joined into a single human-readable string. |
| `searchNotes` | Returns the subset of notes that contain the `query` substring (case-insensitive), joined into a single string. |
| `clearNotes` | Empties the notebook and returns a confirmation string. |

Use a concrete model value such as `OpenAIModels.Chat.GPT4oMini`.

## Orchestration requirements

The agent's strategy must be implemented imperatively as a function body — your
code is responsible for running the LLM/tool loop until the model produces a
plain assistant message with no further tool calls. Concretely:

- Issue an LLM request with the user's input.
- While the model's response asks for tool calls, run them and feed the results
  back to the model.
- When the model finally returns assistant content, return that content as the
  agent's `String` output.

Call `installExtraFeatures()` so tests can attach observers (testing feature,
event handler).

## Acceptance criteria

`./gradlew :tasks:05-functional-agent-tools:submissionTest` must pass:

- A request that requires adding a note **and** then listing notes results in
  both tool calls being made in order, and the final answer reflects what the
  notebook contains.
- A request that searches for a keyword over a pre-populated notebook calls
  `search_notes` and returns content that mentions the matched note(s).
- The mutations performed by the tools are observable on the supplied
  `notebook` instance after the run finishes.

## Forbidden

- Implementing the strategy with the graph DSL (`strategy<...> { ... }`,
  `nodeLLMRequest`, `nodeExecuteTool`, `node {}`, `then`, etc.). This task is
  specifically about the imperative/functional strategy path.
- Hardcoding the assistant's final answer without actually running the
  mocked LLM/tool loop.
- Allocating a new `Notebook` instance inside `buildAgent` instead of using
  the supplied one.
- File, network, or stdin I/O.
