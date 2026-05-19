# Task 01 — Spaceport helpdesk chatbot

## Objective

Build a minimal helpdesk chatbot for a fictional orbital spaceport support
desk. The chatbot is a LangGraph graph that maintains a running conversation:
each time the graph is invoked, the new user message is appended to the
conversation, the chat model is asked for a reply, and the reply is appended
too. Successive invocations on the same graph must preserve the prior
conversation.

## File

Implement in `solution.py` at the root of this task directory (same folder as
this instruction).

## Required API

```python
def build_chatbot_graph(llm: BaseChatModel):
    ...
```

- `llm` is a `langchain_core.language_models.BaseChatModel` provided by the
  test. Your graph must use this exact instance to produce replies (no
  hard-coded strings, no other model construction).
- The function must return a compiled, runnable LangGraph graph (an object
  you can call `.invoke(...)` on).

## Required graph structure

- The graph must contain a node named exactly `"chatbot"`.
- The graph's state must expose a `messages` field that **accumulates** across
  invocations: invoking the graph twice with two different user messages must
  result in a state that contains both user messages and both replies, in
  order. A state that overwrites messages on each invocation is incorrect.

## Constraints

- Python 3.10+.
- No network calls, API keys, Tavily, OpenAI, Anthropic, or cloud model
  initialization.
- No `init_chat_model`, environment lookups, or other indirect model
  construction. Use only the `llm` passed in.
- No randomness, sleeps, or wall-clock dependence.
- Do not modify files under `tests/`.