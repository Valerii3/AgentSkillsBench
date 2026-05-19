# Task 05 - Information gathering prompt builder

## Objective

Implement a two-phase prompt-builder assistant for the spaceport operations team.
The graph first gathers enough structured mission requirements from the user, then switches to a prompt-generation node after the info model emits a `PromptInstructions` tool call.

This task measures conditional routing over message types, a tool-call bridge using `ToolMessage`, and separate LLM calls for the info-gathering and prompt-generation phases.

## File

Implement in `solution.py` at this task root.

## Required API

```python
def build_prompt_gathering_graph(
    info_llm: BaseChatModel,
    prompt_llm: BaseChatModel | None = None,
):
    ...
```

- `info_llm` is used by the `info` node.
- `prompt_llm` is used by the `prompt` node. If it is `None`, use `info_llm`.
- Return the compiled graph with an `InMemorySaver` checkpointer.

Also export:

```python
class PromptInstructions(BaseModel):
    objective: str
    variables: list[str]
    constraints: list[str]
    requirements: list[str]
```

Define `State` as a `TypedDict` with:

```python
messages: Annotated[list, add_messages]
```

## Required behavior

- The `info` node prepends a `SystemMessage` that asks for the objective, variables, constraints, and requirements.
- The `info` node must call `info_llm.bind_tools([PromptInstructions])` and invoke the bound model.
- If the latest message is an `AIMessage` with tool calls, route to `add_tool_message`.
- `add_tool_message` must append a `ToolMessage` with content exactly `"Prompt generated!"` and the same `tool_call_id` as the latest tool call.
- After `add_tool_message`, route to `prompt`.
- The `prompt` node should build a prompt-generation message list from the first `PromptInstructions` tool-call args and call `prompt_llm.invoke(...)`.
- If the latest message is not a `HumanMessage` and has no tool call, route to `END`.
- If the latest message is a `HumanMessage`, route back to `info`.

## Constraints

- Python 3.10+.
- No network, API keys, OpenAI, Anthropic, or cloud model initialization.
- No randomness, sleeps, or wall-clock dependence.

## Grading

```bash
pip install -r requirements.txt
pytest tests/test_task.py -q
```

Do not modify files under `tests/`.
