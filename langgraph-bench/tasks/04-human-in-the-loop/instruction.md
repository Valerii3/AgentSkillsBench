# Task 04 - Human-in-the-loop interrupt

## Objective

Build the checkpointed spaceport dispatcher with a human handoff path.
The graph must expose a `human_assistance` tool that pauses with `interrupt(...)` and resumes with `Command(resume=...)`.

The tests use a fake chat model that requests the `human_assistance` tool, then resumes with deterministic human data. No real model or external search is involved.

## File

Implement in `solution.py` at this task root.

## Required API

```python
def build_human_assistance_graph(
    llm: BaseChatModel,
    extra_tools: list[BaseTool] | None = None,
):
    ...
```

- Create a `@tool` named exactly `human_assistance` with a single argument `query: str`.
- Inside that tool, call `interrupt({"query": query})` and return `human_response["data"]`.
- Build `tools = [*extra_tools, human_assistance]` where `extra_tools` defaults to an empty list.
- Bind the tools with `llm.bind_tools(tools)` and call the bound model from the `chatbot` node.
- The chatbot node must reject multiple parallel tool calls by asserting or raising when more than one tool call appears.
- Use `ToolNode(tools)` for the `tools` node.
- Compile with `InMemorySaver()`.

Define `State` as a `TypedDict` with:

```python
messages: Annotated[list, add_messages]
```

## Required graph structure

- Nodes: `chatbot` and `tools`.
- Edges: `START -> chatbot`, `tools -> chatbot`.
- Conditional edge from `chatbot` using `tools_condition`, mapping `"tools"` to the tools node and `"__end__"` to `END`.

## Constraints

- Python 3.10+.
- No network, API keys, Tavily, OpenAI, Anthropic, or cloud model initialization.
- No `input()`, `readline`, sleeps, randomness, or wall-clock dependence.
- Human input must flow through LangGraph `interrupt` and `Command(resume=...)`.

## Grading

```bash
pip install -r requirements.txt
pytest tests/test_task.py -q
```

Do not modify files under `tests/`.
