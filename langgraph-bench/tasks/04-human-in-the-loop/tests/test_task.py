"""Tests for langgraph-04-human-in-the-loop."""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

import pytest

_TASK_ROOT = Path(__file__).resolve().parents[1]
if str(_TASK_ROOT) not in sys.path:
    sys.path.insert(0, str(_TASK_ROOT))

from langchain_core.callbacks import CallbackManagerForLLMRun
from langchain_core.language_models import BaseChatModel
from langchain_core.messages import AIMessage, BaseMessage, HumanMessage, ToolMessage
from langchain_core.outputs import ChatGeneration, ChatResult
from langgraph.graph.state import CompiledStateGraph
from langgraph.types import Command

import solution


class _HumanToolFake(BaseChatModel):
    def __init__(self) -> None:
        super().__init__()
        self._calls: list[list[BaseMessage]] = []
        self._bound_tool_names: list[str] = []

    def bind_tools(self, tools: list[Any], **kwargs: Any):  # type: ignore[override]
        self._bound_tool_names = [tool.name for tool in tools]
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
                        "name": "human_assistance",
                        "args": {"query": "Need expert guidance"},
                        "id": "human_call_1",
                        "type": "tool_call",
                    }
                ],
            )
            return ChatResult(generations=[ChatGeneration(message=msg)])
        return ChatResult(generations=[ChatGeneration(message=AIMessage(content="FINAL"))])

    @property
    def _llm_type(self) -> str:
        return "human-tool-fake"


class _TwoToolCallsFake(_HumanToolFake):
    def _generate(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: CallbackManagerForLLMRun | None = None,
        **kwargs: Any,
    ) -> ChatResult:
        self._calls.append(list(messages))
        msg = AIMessage(
            content="",
            tool_calls=[
                {
                    "name": "human_assistance",
                    "args": {"query": "first"},
                    "id": "human_call_1",
                    "type": "tool_call",
                },
                {
                    "name": "human_assistance",
                    "args": {"query": "second"},
                    "id": "human_call_2",
                    "type": "tool_call",
                },
            ],
        )
        return ChatResult(generations=[ChatGeneration(message=msg)])


def test_returns_compiled_graph_with_expected_nodes() -> None:
    llm = _HumanToolFake()
    graph = solution.build_human_assistance_graph(llm)
    assert isinstance(graph, CompiledStateGraph)
    nodes = set(graph.get_graph().nodes)
    assert {"chatbot", "tools"}.issubset(nodes)
    assert "human_assistance" in llm._bound_tool_names


def test_human_assistance_interrupts_with_query_payload() -> None:
    graph = solution.build_human_assistance_graph(_HumanToolFake())
    out = graph.invoke(
        {"messages": [HumanMessage(content="please ask a person")]},
        {"configurable": {"thread_id": "hitl-thread"}},
    )

    interrupts = out.get("__interrupt__")
    assert interrupts and interrupts[0].value == {"query": "Need expert guidance"}
    assert out["messages"][-1].tool_calls[0]["name"] == "human_assistance"


def test_resume_command_returns_human_data_as_tool_message_and_finishes() -> None:
    llm = _HumanToolFake()
    graph = solution.build_human_assistance_graph(llm)
    config = {"configurable": {"thread_id": "resume-thread"}}

    first = graph.invoke({"messages": [HumanMessage(content="please ask a person")]}, config)
    assert first.get("__interrupt__")

    resumed = graph.invoke(Command(resume={"data": "Use checkpointed interrupts."}), config)
    tool_messages = [m for m in resumed["messages"] if isinstance(m, ToolMessage)]

    assert tool_messages
    assert tool_messages[-1].content == "Use checkpointed interrupts."
    assert resumed["messages"][-1].content == "FINAL"
    assert len(llm._calls) == 2


def test_multiple_tool_calls_are_rejected() -> None:
    graph = solution.build_human_assistance_graph(_TwoToolCallsFake())
    with pytest.raises(AssertionError):
        graph.invoke(
            {"messages": [HumanMessage(content="ask twice")]},
            {"configurable": {"thread_id": "guard-thread"}},
        )
