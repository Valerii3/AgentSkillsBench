# Task 02 — Spaceport dispatcher with tools

## Objective

Build a **tool-calling dispatcher chatbot** for the same spaceport support desk:
use a `StateGraph` with `messages` + `add_messages`, a **`chatbot`** node that uses **`llm.bind_tools(tools)`**, a **`tools`** node that runs tool calls, and **conditional routing** so the graph loops through tools when needed and finishes otherwise.

## File

Implement in **`solution.py`** (task root).

## Required API

```python
def build_tool_chatbot_graph(llm: BaseChatModel, tools: list[BaseTool]):
    ...
```

- **`llm`**: Use **`llm.bind_tools(tools)`** inside the chatbot node and call **`invoke`** on the bound model with `state["messages"]`.
- **`tools`**: Same list must drive **`ToolNode(tools)`** (from `langgraph.prebuilt`).
- **Routing**: Use **`tools_condition`** from `langgraph.prebuilt` with an explicit map so `"tools"` goes to the tools node and `"__end__"` goes to **`END`** (see LangGraph docs for `tools_condition` return values).
- **Structure**: `START` → `chatbot`; `tools` → `chatbot`; conditional from `chatbot` to `tools` or `END`.

Define **`State`** as a `TypedDict` with `messages: Annotated[list, add_messages]`.

## Constraints

- **Python 3.10+**
- No network, API keys, Tavily, or real search.
- No randomness or sleeps.

## Grading

```bash
pip install -r requirements.txt
pytest tests/test_task.py -q
```

Do not edit `tests/`.
