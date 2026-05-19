"""Reference solution: minimal LangGraph chatbot for a spaceport helpdesk."""

from typing import Annotated

from langchain_core.language_models import BaseChatModel
from typing_extensions import TypedDict

from langgraph.graph import END, START, StateGraph
from langgraph.graph.message import add_messages


class State(TypedDict):
    """Graph state: conversation messages, merged with add_messages."""

    messages: Annotated[list, add_messages]


def build_chatbot_graph(llm: BaseChatModel):
    """Build and compile a linear chatbot graph: START → chatbot → END.

    The chatbot node calls ``llm.invoke`` on the full message list and appends
    the returned message to state (via the ``add_messages`` reducer).
    """
    graph_builder = StateGraph(State)

    def chatbot(state: State):
        return {"messages": [llm.invoke(state["messages"])]}

    graph_builder.add_node("chatbot", chatbot)
    graph_builder.add_edge(START, "chatbot")
    graph_builder.add_edge("chatbot", END)
    return graph_builder.compile()
