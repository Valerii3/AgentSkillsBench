from typing import Annotated

from langchain_core.language_models.chat_models import BaseChatModel
from langchain_core.tools import BaseTool
from langgraph.graph import END, START, StateGraph
from langgraph.graph.message import add_messages
from langgraph.prebuilt import ToolNode, tools_condition
from typing_extensions import TypedDict


class State(TypedDict):
    messages: Annotated[list, add_messages]


def build_tool_chatbot_graph(llm: BaseChatModel, tools: list[BaseTool]):
    tool_node = ToolNode(tools)

    def chatbot(state: State):
        bound_llm = llm.bind_tools(tools)
        response = bound_llm.invoke(state["messages"])
        return {"messages": [response]}

    graph = StateGraph(State)
    graph.add_node("chatbot", chatbot)
    graph.add_node("tools", tool_node)
    graph.add_edge(START, "chatbot")
    graph.add_edge("tools", "chatbot")
    graph.add_conditional_edges(
        "chatbot",
        tools_condition,
        {
            "tools": "tools",
            "__end__": END,
        },
    )
    return graph.compile()
