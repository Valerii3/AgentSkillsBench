# Task 03 - Add memory with checkpointing

## Objective

Extend the spaceport tool-calling dispatcher with LangGraph checkpoint memory.
The graph should keep conversation state across calls when the caller uses the same `thread_id`, while separate `thread_id` values remain isolated.

Use this shape: `messages` uses the `add_messages` reducer, the graph has `chatbot` and `tools` nodes, tool calls route through `ToolNode`, and the graph is compiled with an `InMemorySaver` checkpointer.

## File

Implement in `solution.py` at this task root.

## Required API

```python
def build_memory_tool_chatbot_graph(llm: BaseChatModel, tools: list[BaseTool]):
    ...
```

- `llm`: bind the supplied tools with `llm.bind_tools(tools)`, then call `invoke` on the bound model from the `chatbot` node using `state["messages"]`.
- `tools`: pass the same list into `ToolNode(tools)`.
- Return the compiled graph.

Define `State` as a `TypedDict` with:

```python
messages: Annotated[list, add_messages]
```

## Required graph structure

- Nodes: `chatbot` and `tools`.
- Edges: `START -> chatbot`, `tools -> chatbot`.
- Conditional edge from `chatbot` using `tools_condition`, mapping `"tools"` to the tools node and `"__end__"` to `END`.
- Compile with `InMemorySaver()` using `graph_builder.compile(checkpointer=memory)`.

## Constraints

- Python 3.10+.
- No network, API keys, Tavily, OpenAI, Anthropic, or cloud model initialization.
- No module-level mutable conversation list as a replacement for checkpointing.
- No randomness, sleeps, or wall-clock dependence.

## Grading

```bash
pip install -r requirements.txt
pytest tests/test_task.py -q
```

Do not modify files under `tests/`.
