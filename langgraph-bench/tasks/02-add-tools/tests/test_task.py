"""Tests for langgraph-02-add-tools."""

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
    return f"TOOL_RESULT:{q}"


class _ToolThenFinalFake(BaseChatModel):
    """First response: tool call to ``lookup``; second: plain AIMessage."""

    def __init__(self) -> None:
        super().__init__()
        self._calls: list[int] = []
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
        self._calls.append(1)
        if len(self._calls) == 1:
            msg = AIMessage(
                content="",
                tool_calls=[
                    {
                        "name": "lookup",
                        "args": {"q": "needle"},
                        "id": "tool_call_lookup_1",
                        "type": "tool_call",
                    }
                ],
            )
            return ChatResult(generations=[ChatGeneration(message=msg)])
        msg = AIMessage(content="DONE")
        return ChatResult(generations=[ChatGeneration(message=msg)])

    @property
    def _llm_type(self) -> str:
        return "tool-then-final-fake"


def test_returns_compiled_graph_with_expected_nodes() -> None:
    llm = _ToolThenFinalFake()
    graph = solution.build_tool_chatbot_graph(llm, [lookup])
    assert isinstance(graph, CompiledStateGraph)
    nodes = set(graph.get_graph().nodes)
    assert "chatbot" in nodes and "tools" in nodes


def test_tool_loop_then_end() -> None:
    llm = _ToolThenFinalFake()
    graph = solution.build_tool_chatbot_graph(llm, [lookup])
    out = graph.invoke({"messages": [HumanMessage(content="run")]})
    msgs = out["messages"]
    tool_msgs = [m for m in msgs if isinstance(m, ToolMessage)]
    assert tool_msgs and "TOOL_RESULT:needle" in tool_msgs[0].content
    assert msgs[-1].content == "DONE"
    assert sum(1 for m in msgs if isinstance(m, AIMessage)) == 2
    assert len(llm._calls) == 2
    assert [tool.name for tool in llm._bound_tools] == ["lookup"]


def test_fails_without_langgraph_tool_node_pattern() -> None:
    """Sanity: empty stub would not satisfy isinstance / routing."""
    llm = _ToolThenFinalFake()
    graph = solution.build_tool_chatbot_graph(llm, [lookup])
    out = graph.invoke({"messages": [HumanMessage(content="x")]})
    assert "__interrupt__" not in out or out.get("__interrupt__") in (None, [])
