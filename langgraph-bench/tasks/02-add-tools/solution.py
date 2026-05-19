"""Reference: tool-calling spaceport dispatcher loop."""

from typing import Annotated

from langchain_core.language_models import BaseChatModel
from langchain_core.tools import BaseTool
from typing_extensions import TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.message import add_messages
from langgraph.prebuilt import ToolNode, tools_condition


class State(TypedDict):
    messages: Annotated[list, add_messages]


def build_tool_chatbot_graph(llm: BaseChatModel, tools: list[BaseTool]):
    """START → chatbot ⇄ tools loop (ToolNode + ``tools_condition``), then END.

    ``tools`` must be the same list passed to ``bind_tools`` and ``ToolNode``.
    """
    graph_builder = StateGraph(State)
    llm_with_tools = llm.bind_tools(tools)

    def chatbot(state: State):
        return {"messages": [llm_with_tools.invoke(state["messages"])]}

    tool_node = ToolNode(tools)

    graph_builder.add_node("chatbot", chatbot)
    graph_builder.add_node("tools", tool_node)
    graph_builder.add_edge(START, "chatbot")
    graph_builder.add_conditional_edges(
        "chatbot",
        tools_condition,
        {"tools": "tools", "__end__": END},
    )
    graph_builder.add_edge("tools", "chatbot")
    return graph_builder.compile()
