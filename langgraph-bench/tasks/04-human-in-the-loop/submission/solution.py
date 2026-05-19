from __future__ import annotations

from typing import Annotated
from typing_extensions import TypedDict

from langchain_core.language_models.chat_models import BaseChatModel
from langchain_core.tools import BaseTool, tool
from langgraph.checkpoint.memory import InMemorySaver
from langgraph.graph import END, START, StateGraph, add_messages
from langgraph.prebuilt import ToolNode, tools_condition
from langgraph.types import interrupt


class State(TypedDict):
    messages: Annotated[list, add_messages]


def build_human_assistance_graph(
    llm: BaseChatModel,
    extra_tools: list[BaseTool] | None = None,
):
    extra_tools = extra_tools or []

    @tool("human_assistance")
    def human_assistance(query: str):
        human_response = interrupt({"query": query})
        return human_response["data"]

    tools = [*extra_tools, human_assistance]
    bound_llm = llm.bind_tools(tools)

    def chatbot(state: State):
        response = bound_llm.invoke(state["messages"])
        tool_calls = getattr(response, "tool_calls", None) or []
        if len(tool_calls) > 1:
            raise AssertionError("Multiple parallel tool calls are not supported")
        return {"messages": [response]}

    graph = StateGraph(State)
    graph.add_node("chatbot", chatbot)
    graph.add_node("tools", ToolNode(tools))
    graph.add_edge(START, "chatbot")
    graph.add_edge("tools", "chatbot")
    graph.add_conditional_edges(
        "chatbot",
        tools_condition,
        {"tools": "tools", "__end__": END},
    )

    return graph.compile(checkpointer=InMemorySaver())
