# Task 03 — Spaceport dispatcher with memory

## Objective

Extend the tool-calling dispatcher so that conversation state is preserved
across separate calls to the graph when the caller supplies the same
conversation identifier, while different identifiers remain fully isolated.
Concretely: two consecutive invocations with the same identifier must let the
chatbot see the earlier messages; an invocation with a fresh identifier must
start from an empty history.

## File

Implement in `solution.py` at the root of this task directory.

## Required API

```python
def build_memory_tool_chatbot_graph(llm: BaseChatModel, tools: list[BaseTool]):
    ...
```

The function inputs, the chatbot/tools structure, and the message-accumulation
rule are the same as in Task 02. The difference is persistence:

- The compiled graph must support per-conversation persistence via LangGraph's
  built-in checkpointing mechanism. Callers must be able to invoke the graph
  with a configuration that names a conversation identifier (the test uses
  `configurable.thread_id`), and the graph must keep state across those
  invocations under each identifier independently.
- Persistence must be in-memory only (no filesystem, no external store).

## Required graph structure

- Node names: `"chatbot"` and `"tools"` exactly.
- Routing is the same as Task 02: chatbot → tools when the model requests a
  tool, tools → chatbot afterwards, otherwise terminate.

## Constraints

- Python 3.10+.
- No network calls, API keys, or real model providers.
- Do NOT replace checkpointing with a module-level mutable list or any other
  ad-hoc store: the test inspects the graph's actual checkpointer behaviour.
- No randomness or sleeps.
- Do not modify files under `tests/`.