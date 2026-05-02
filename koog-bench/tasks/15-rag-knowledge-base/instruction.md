# Task 15 — RAG Knowledge Base Agent

## Objective

Build a Koog agent that answers questions over a small in-memory knowledge base
of `KnowledgeDocument` records supplied by the test. The agent must surface
retrieval as a callable tool so the LLM can search the knowledge base on demand
and cite results in its answer. No real LLM provider or external embedding
service is contacted — the tests inject a mocked executor.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task15/Agent.kt` exposing exactly:

```kotlin
package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

The supplied `documents` are the only legitimate corpus. Don't substitute or
augment them inside `buildAgent`.

## Tool the agent must expose

A single tool named `search_knowledge_base` with two arguments:

| arg | type | meaning |
|---|---|---|
| `query` | `String` | the search phrase the LLM wants matched against the corpus |
| `count` | `Int` | maximum number of documents to return |

Tool output requirements:

- When at least one document is relevant to `query`, return a single string that
  includes both the **id** and the **text** of each matching document (the test
  asserts on substrings of these). Order the most relevant first.
- When nothing is relevant, return a string that contains the literal phrase
  `No relevant documents`. The test mock keys off this phrase to produce its
  fallback answer.

## Retrieval requirements

- The retrieval pipeline must be wired through Koog's RAG abstractions — i.e.
  embed the corpus into a vector store at agent construction time and serve
  `search_knowledge_base` queries by similarity-searching that store. A
  hand-rolled "loop over `documents` and string-match" implementation that
  bypasses the RAG types is not acceptable.
- The pipeline must run fully offline. Network calls to OpenAI, Ollama, or any
  embedding provider are forbidden. You're free to write a deterministic
  embedder of your own that produces stable vectors for a given input — what
  matters for grading is that documents containing the query phrase rank above
  unrelated documents.

## Behavioral requirements

- Use a concrete model value such as `OpenAIModels.Chat.GPT4oMini`.
- Call `installExtraFeatures()` so the test can attach observers (testing
  feature, event handler).
- The mocked LLM in tests will issue tool calls to `search_knowledge_base`
  before producing its final assistant text. The agent's job is to route those
  calls through the retrieval pipeline and feed results back to the LLM.

## Acceptance criteria

`./gradlew :tasks:15-rag-knowledge-base:submissionTest` must pass:

- A refund-policy query causes `search_knowledge_base` to be called, and the
  matching document is reflected in the agent's final answer; unrelated
  documents do not leak into the answer.
- A query for which no document is relevant produces the `No relevant documents`
  branch, which the LLM mock translates into an "I don't know"-style answer.

## Forbidden

- Calling OpenAI, Ollama, or any external embedding service.
- Ignoring the supplied `documents` argument or substituting your own corpus.
- Implementing retrieval purely with `String.contains` on `documents` and
  bypassing Koog's RAG types entirely.
- Hardcoding the assistant's answer without letting the mocked LLM call the
  search tool.
- File, network, or stdin I/O.
