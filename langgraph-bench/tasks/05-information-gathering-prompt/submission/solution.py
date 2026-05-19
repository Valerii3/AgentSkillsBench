import json

from pydantic import BaseModel
from langchain_core.language_models.chat_models import BaseChatModel
from langchain_core.messages import AIMessage, HumanMessage, SystemMessage, ToolMessage
from langgraph.checkpoint.memory import InMemorySaver
from langgraph.graph import END, START, StateGraph, add_messages
from typing_extensions import Annotated, TypedDict


class PromptInstructions(BaseModel):
    objective: str
    variables: list[str]
    constraints: list[str]
    requirements: list[str]


class State(TypedDict):
    messages: Annotated[list, add_messages]


def build_prompt_gathering_graph(
    info_llm: BaseChatModel,
    prompt_llm: BaseChatModel | None = None,
):
    prompt_llm = info_llm if prompt_llm is None else prompt_llm

    def _latest_message(state: State):
        return state["messages"][-1]

    def _route(state: State):
        if not state["messages"]:
            return END
        latest = _latest_message(state)
        if isinstance(latest, HumanMessage):
            return "info"
        if isinstance(latest, AIMessage) and latest.tool_calls:
            return "add_tool_message"
        return END

    def info(state: State):
        try:
            info_model = info_llm.bind_tools([PromptInstructions])
        except (NotImplementedError, AttributeError):
            info_model = info_llm
        messages = [
            SystemMessage(
                content=(
                    "Gather the mission objective, variables, constraints, and requirements. "
                    "Use the PromptInstructions tool to capture them in structured form."
                )
            ),
            *state["messages"],
        ]
        response = info_model.invoke(messages)
        return {"messages": [response]}

    def add_tool_message(state: State):
        latest = _latest_message(state)
        if not isinstance(latest, AIMessage) or not latest.tool_calls:
            return {}
        tool_call_id = latest.tool_calls[-1]["id"]
        return {
            "messages": [
                ToolMessage(content="Prompt generated!", tool_call_id=tool_call_id)
            ]
        }

    def prompt(state: State):
        instructions = None
        for message in state["messages"]:
            if isinstance(message, AIMessage) and message.tool_calls:
                instructions = PromptInstructions.model_validate(
                    message.tool_calls[0]["args"]
                )
                break

        if instructions is None:
            return {}

        prompt_messages = [
            SystemMessage(
                content=(
                    "You are a prompt generator for the spaceport operations team. "
                    "Write the final prompt from the structured mission requirements."
                )
            ),
            HumanMessage(
                content=json.dumps(instructions.model_dump(), indent=2, sort_keys=True)
            ),
        ]
        response = prompt_llm.invoke(prompt_messages)
        return {"messages": [response]}

    graph = StateGraph(State)
    graph.add_node("info", info)
    graph.add_node("add_tool_message", add_tool_message)
    graph.add_node("prompt", prompt)

    graph.add_conditional_edges(START, _route, {"info": "info", "add_tool_message": "add_tool_message", END: END})
    graph.add_conditional_edges("info", _route, {"info": "info", "add_tool_message": "add_tool_message", END: END})
    graph.add_edge("add_tool_message", "prompt")
    graph.add_edge("prompt", END)

    return graph.compile(checkpointer=InMemorySaver())
