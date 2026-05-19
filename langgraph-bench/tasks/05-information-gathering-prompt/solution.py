"""Reference solution: spaceport information-gathering prompt-builder graph."""

from typing import Annotated

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import AIMessage, HumanMessage, SystemMessage, ToolMessage
from pydantic import BaseModel
from typing_extensions import TypedDict

from langgraph.checkpoint.memory import InMemorySaver
from langgraph.graph import END, START, StateGraph
from langgraph.graph.message import add_messages


INFO_TEMPLATE = """You are helping a spaceport operations lead draft a reusable mission prompt template.

Collect the following information:

- What the objective of the prompt is
- What variables will be passed into the prompt template
- Any constraints for what the output should NOT do
- Any requirements that the output MUST adhere to

If any item is missing or unclear, ask focused follow-up questions. Do not guess.

After you have all required details, call the relevant tool."""

PROMPT_SYSTEM = """Using the following mission requirements, write a high-quality prompt template:

{reqs}"""


class State(TypedDict):
    messages: Annotated[list, add_messages]


class PromptInstructions(BaseModel):
    """Structured requirements collected before generating the final prompt."""

    objective: str
    variables: list[str]
    constraints: list[str]
    requirements: list[str]


def get_messages_info(messages: list):
    return [SystemMessage(content=INFO_TEMPLATE)] + messages


def get_prompt_messages(messages: list):
    tool_call = None
    other_msgs = []
    for message in messages:
        if isinstance(message, AIMessage) and message.tool_calls:
            tool_call = message.tool_calls[0]["args"]
        elif isinstance(message, ToolMessage):
            continue
        elif tool_call is not None:
            other_msgs.append(message)
    return [SystemMessage(content=PROMPT_SYSTEM.format(reqs=tool_call))] + other_msgs


def route_messages(state: State):
    messages = state["messages"]
    last_message = messages[-1]
    if isinstance(last_message, AIMessage) and last_message.tool_calls:
        return "add_tool_message"
    if not isinstance(last_message, HumanMessage):
        return END
    return "info"


def build_prompt_gathering_graph(
    info_llm: BaseChatModel,
    prompt_llm: BaseChatModel | None = None,
):
    """Build the gather-structured-info then generate-prompt graph."""
    prompt_model = prompt_llm or info_llm
    info_llm_with_tool = info_llm.bind_tools([PromptInstructions])
    workflow = StateGraph(State)

    def info_chain(state: State):
        messages = get_messages_info(state["messages"])
        response = info_llm_with_tool.invoke(messages)
        return {"messages": [response]}

    def prompt_gen_chain(state: State):
        messages = get_prompt_messages(state["messages"])
        response = prompt_model.invoke(messages)
        return {"messages": [response]}

    def add_tool_message(state: State):
        latest = state["messages"][-1]
        return {
            "messages": [
                ToolMessage(
                    content="Prompt generated!",
                    tool_call_id=latest.tool_calls[0]["id"],
                )
            ]
        }

    workflow.add_node("info", info_chain)
    workflow.add_node("prompt", prompt_gen_chain)
    workflow.add_node("add_tool_message", add_tool_message)
    workflow.add_conditional_edges(
        "info",
        route_messages,
        {"add_tool_message": "add_tool_message", "info": "info", "__end__": END},
    )
    workflow.add_edge("add_tool_message", "prompt")
    workflow.add_edge("prompt", END)
    workflow.add_edge(START, "info")
    return workflow.compile(checkpointer=InMemorySaver())
