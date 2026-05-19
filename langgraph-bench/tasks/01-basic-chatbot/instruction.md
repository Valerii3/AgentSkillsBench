# Task 01 — Spaceport helpdesk chatbot

## Objective

Implement a **minimal helpdesk chatbot** for a fictional orbital spaceport support desk.
Use one state key `messages` with the `add_messages` reducer, a single **`chatbot`** node, and edges **`START` → `chatbot` → `END`**.

The node must call the injected chat model on the current message list and return the model output as an update to `messages` (so new replies are **appended**, not replacing the whole list).

## File to edit

Put your implementation in **`solution.py`** at the root of this task directory (same folder as `instruction.md`).

## Required API

Define:

```python
def build_chatbot_graph(llm: BaseChatModel):
    ...
```

- **Parameter:** `llm` — a `langchain_core.language_models.BaseChatModel` instance. Your graph must use **`llm.invoke(...)`** inside the chatbot node (on the message list from state), not a hard-coded string response.
- **Return value:** the **compiled** graph from `StateGraph(...).compile()` (a runnable graph you can call `.invoke` on).

Also define a **`State` `TypedDict`** with a single key:

- `messages`, annotated with **`Annotated[list, add_messages]`** (import `add_messages` from `langgraph.graph.message`).

Use the node name **`"chatbot"`** exactly.

## Constraints

- **Python 3.10+** (matches pinned LangGraph 1.1.x wheels).
- **No** OpenAI, Anthropic, Tavily, or other network/API calls.
- **No** `init_chat_model`, environment API keys, or cloud models.
- **No** randomness, sleeps, or wall-clock dependence.
- Use only LangGraph / LangChain Core patterns appropriate for this task.

## Grading

From this task directory:

```bash
pip install -r requirements.txt
pytest tests/test_task.py -q
```

Do not modify files under `tests/`.
