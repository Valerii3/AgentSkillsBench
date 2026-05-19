"""Tests for langgraph-03-add-memory."""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

_TASK_ROOT = Path(__file__).resolve().parents[1]
if str(_TASK_ROOT) not in sys.path:
    sys.path.insert(0, str(_TASK_ROOT))

from langchain_core.callbacks import CallbackManagerForLLMRun
from langchain_core.language_models import BaseChatModel
from langchain_core.messages import AIMessage, BaseMessage, HumanMessage, ToolMessage
from langchain_core.outputs import ChatGeneration, ChatResult
from langchain_core.tools import tool
from langgraph.graph.state import CompiledStateGraph

import solution


@tool
def lookup(q: str) -> str:
    """Look up by query string."""
    return f"LOOKUP:{q}"


def _human_texts(messages: list[BaseMessage]) -> list[str]:
    return [str(m.content) for m in messages if isinstance(m, HumanMessage)]


class _MemoryFakeChatModel(BaseChatModel):
    """Replies with the full human-message history it can see."""

    def __init__(self) -> None:
        super().__init__()
        self._calls: list[list[BaseMessage]] = []
        self._bound_tools: list[Any] = []

    def bind_tools(self, tools: list[Any], **kwargs: Any):  # type: ignore[override]
        self._bound_tools = list(tools)
        return self

    def _generate(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: CallbackManagerForLLMRun | None = None,
        **kwargs: Any,
    ) -> ChatResult:
        self._calls.append(list(messages))
        content = "HISTORY:" + "|".join(_human_texts(messages))
        return ChatResult(generations=[ChatGeneration(message=AIMessage(content=content))])

    @property
    def _llm_type(self) -> str:
        return "memory-fake"


class _ToolThenFinalFake(BaseChatModel):
    def __init__(self) -> None:
        super().__init__()
        self._calls: list[list[BaseMessage]] = []
        self._bound_tools: list[Any] = []

    def bind_tools(self, tools: list[Any], **kwargs: Any):  # type: ignore[override]
        self._bound_tools = list(tools)
        return self

    def _generate(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: CallbackManagerForLLMRun | None = None,
        **kwargs: Any,
    ) -> ChatResult:
        self._calls.append(list(messages))
        if len(self._calls) == 1:
            msg = AIMessage(
                content="",
                tool_calls=[
                    {
                        "name": "lookup",
                        "args": {"q": "memory"},
                        "id": "tool_call_lookup_memory",
                        "type": "tool_call",
                    }
                ],
            )
            return ChatResult(generations=[ChatGeneration(message=msg)])
        return ChatResult(generations=[ChatGeneration(message=AIMessage(content="DONE"))])

    @property
    def _llm_type(self) -> str:
        return "tool-then-final-fake"


def test_returns_compiled_graph_with_chatbot_and_tools_nodes() -> None:
    graph = solution.build_memory_tool_chatbot_graph(_MemoryFakeChatModel(), [lookup])
    assert isinstance(graph, CompiledStateGraph)
    nodes = set(graph.get_graph().nodes)
    assert {"chatbot", "tools"}.issubset(nodes)


def test_same_thread_accumulates_conversation_history() -> None:
    llm = _MemoryFakeChatModel()
    graph = solution.build_memory_tool_chatbot_graph(llm, [lookup])
    config = {"configurable": {"thread_id": "same-thread"}}

    first = graph.invoke({"messages": [HumanMessage(content="my name is Ada")]}, config)
    second = graph.invoke({"messages": [HumanMessage(content="what is my name?")]}, config)

    assert first["messages"][-1].content == "HISTORY:my name is Ada"
    assert second["messages"][-1].content == "HISTORY:my name is Ada|what is my name?"
    assert len(second["messages"]) == 4


def test_different_thread_does_not_share_memory() -> None:
    llm = _MemoryFakeChatModel()
    graph = solution.build_memory_tool_chatbot_graph(llm, [lookup])

    graph.invoke(
        {"messages": [HumanMessage(content="my name is Ada")]},
        {"configurable": {"thread_id": "thread-a"}},
    )
    isolated = graph.invoke(
        {"messages": [HumanMessage(content="what is my name?")]},
        {"configurable": {"thread_id": "thread-b"}},
    )

    assert isolated["messages"][-1].content == "HISTORY:what is my name?"
    assert "Ada" not in isolated["messages"][-1].content


def test_tool_loop_still_works_with_checkpointer() -> None:
    llm = _ToolThenFinalFake()
    graph = solution.build_memory_tool_chatbot_graph(llm, [lookup])
    out = graph.invoke(
        {"messages": [HumanMessage(content="please look up memory")]},
        {"configurable": {"thread_id": "tool-thread"}},
    )

    assert [tool.name for tool in llm._bound_tools] == ["lookup"]
    assert any(isinstance(m, ToolMessage) and m.content == "LOOKUP:memory" for m in out["messages"])
    assert out["messages"][-1].content == "DONE"
    assert len(llm._calls) == 2
