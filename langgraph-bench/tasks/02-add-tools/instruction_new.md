# Task 02 — Spaceport dispatcher with tools

## Objective

Extend the helpdesk pattern with tool use. The graph must let the chat model
decide whether to call a tool, run any requested tool, and loop back to the
chat model with the tool's output. When the model produces a final answer
instead of a tool request, the graph must finish.

## File

Implement in `solution.py` at the root of this task directory.

## Required API

```python
def build_tool_chatbot_graph(llm: BaseChatModel, tools: list[BaseTool]):
    ...
```

- `llm`: a `BaseChatModel` provided by the test. The chatbot node must ask
  the model to consider the supplied tools when generating its reply.
- `tools`: the list of `BaseTool` instances the graph should be able to
  invoke.
- The function must return a compiled, runnable LangGraph graph.

## Required graph structure

- The graph must contain a node named exactly `"chatbot"` and a node named
  exactly `"tools"`.
- The graph must start at the chatbot node. When the chatbot's reply contains
  a tool call, control must flow to the tools node, the tool must run, and
  control must return to the chatbot so it can consume the tool's output.
  When the chatbot's reply contains no tool call, the graph must terminate.
- The graph's state must include a `messages` field that accumulates across
  steps, so the tool's output is visible to the chatbot on the next
  iteration.

## Constraints

- Python 3.10+.
- No network calls, API keys, Tavily, or real search/tool services.
- No randomness or sleeps.
- Do not modify files under `tests/`.