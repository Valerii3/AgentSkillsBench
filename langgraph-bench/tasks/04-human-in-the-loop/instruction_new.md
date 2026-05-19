# Task 04 — Human-in-the-loop handoff

## Objective

Extend the dispatcher so the chatbot can pause and ask a human for input.
The graph must expose a tool the model can call when it needs human
assistance. When the tool is called, the graph must pause; when the caller
resumes the graph with a human response, that response becomes the tool's
return value and flows back into the conversation, so the chatbot can react
to it.

## File

Implement in `solution.py` at the root of this task directory.

## Required API

```python
def build_human_assistance_graph(
    llm: BaseChatModel,
    extra_tools: list[BaseTool] | None = None,
):
    ...
```

- `llm`: a `BaseChatModel` provided by the test.
- `extra_tools`: an optional list of additional tools. Defaults to an empty
  list.
- The function must return a compiled, runnable LangGraph graph.

## Required graph structure

- The graph must contain a node named exactly `"chatbot"` and a node named
  exactly `"tools"`.
- The set of tools available to the model must include the union of
  `extra_tools` and one tool contributed by your implementation:
  - **Tool name**: exactly `"human_assistance"`.
  - **Arguments**: one string argument named exactly `"query"`.
  - When called, the tool must use LangGraph's pause-and-resume mechanism to
    suspend the graph with the value `{"query": <the query argument>}`. When
    the caller resumes the graph with a value, that value must become the
    tool's return value.
- The chatbot node must reject responses that try to call more than one tool
  in parallel (asserting or raising is fine).
- Persistence must be in-memory only.

## Constraints

- Python 3.10+.
- No network calls, API keys, or real model providers.
- No `input()`, no reading from stdin, no other source of human input outside
  LangGraph's pause-and-resume mechanism.
- No randomness or sleeps.
- Do not modify files under `tests/`.