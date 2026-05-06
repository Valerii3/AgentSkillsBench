# Task 15 - RAG Knowledge Base Agent

## Goal

Build a Koog agent that answers questions using a small in-memory knowledge base.

The benchmark supplies the corpus as `KnowledgeDocument` records. The agent
should expose retrieval as a tool, let the mocked LLM call that tool, and return
the mocked assistant answer.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task15/
```

Expose this API:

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

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent.
## Task Behavior

The agent should:

- Use the supplied `documents` as the only knowledge corpus.
- Build an in-memory retrieval index during agent construction.
- Expose a search tool that the LLM can call.
- Feed search results back to the LLM.
- Return the mocked assistant answer.

## Required Document Contract

Define `KnowledgeDocument` in package `koogbench.task15`:

```kotlin
data class KnowledgeDocument(val id: String, val text: String)
```

Do not substitute or augment the supplied `documents`.

## Required RAG Contract

Use Koog's RAG/retrieval APIs for the knowledge-base search.

The implementation should use an in-memory document store and an offline,
deterministic retrieval setup. Do not call external embedding services.

The retrieval flow should be compatible with Koog RAG concepts such as document
embedding storage, document embedding, and similarity search.

## Required Tool Contract

Expose one tool with this public Koog tool name:

```text
search_knowledge_base
```

The tool must accept:

- `query: String`
- `count: Int`

When relevant documents are found, return text containing each matching
document's ID and text. For the benchmark refund query, the result should include
the `refund-policy` document and its `30 days` policy text.

When no document is relevant, return text containing:

```text
No relevant documents
```

## Constraints

- Do not call OpenAI, Ollama, or any external embedding service.
- Do not ignore the supplied `documents`.
- Do not implement retrieval purely as direct string matching without Koog RAG
  storage/search types.
- Do not hardcode the final assistant answer.
- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task15/
```
