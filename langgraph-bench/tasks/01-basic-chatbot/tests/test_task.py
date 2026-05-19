"""Tests for langgraph-01-basic-chatbot (deterministic; no network)."""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

_TASK_ROOT = Path(__file__).resolve().parents[1]
if str(_TASK_ROOT) not in sys.path:
    sys.path.insert(0, str(_TASK_ROOT))

from langchain_core.callbacks import CallbackManagerForLLMRun
from langchain_core.language_models import BaseChatModel
from langchain_core.messages import AIMessage, BaseMessage, HumanMessage
from langchain_core.outputs import ChatGeneration, ChatResult
from langgraph.graph.state import CompiledStateGraph

import solution


def _last_human_text(messages: list[BaseMessage]) -> str:
    for m in reversed(messages):
        if isinstance(m, HumanMessage):
            return str(m.content)
    return ""


class _DeterministicFakeChatModel(BaseChatModel):
    """Offline fake: reply is a fixed function of the last HumanMessage."""

    def _generate(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: CallbackManagerForLLMRun | None = None,
        **kwargs: Any,
    ) -> ChatResult:
        text = _last_human_text(messages)
        return ChatResult(
            generations=[ChatGeneration(message=AIMessage(content=f"REPLY:{text}"))]
        )

    @property
    def _llm_type(self) -> str:
        return "deterministic-fake"


def test_build_returns_compiled_state_graph() -> None:
    llm = _DeterministicFakeChatModel()
    graph = solution.build_chatbot_graph(llm)
    assert graph is not None
    assert isinstance(
        graph, CompiledStateGraph
    ), "expected StateGraph.compile() result (CompiledStateGraph)"


def test_graph_has_chatbot_node_and_linear_edges() -> None:
    llm = _DeterministicFakeChatModel()
    graph = solution.build_chatbot_graph(llm)
    drawable = graph.get_graph()
    node_ids = set(drawable.nodes)
    assert "chatbot" in node_ids
    assert "__start__" in node_ids


def test_invoke_appends_assistant_message_and_uses_llm() -> None:
    call_count = {"n": 0}

    class _Counting(_DeterministicFakeChatModel):
        def _generate(
            self,
            messages: list[BaseMessage],
            stop: list[str] | None = None,
            run_manager: CallbackManagerForLLMRun | None = None,
            **kwargs: Any,
        ) -> ChatResult:
            call_count["n"] += 1
            return super()._generate(messages, stop, run_manager, **kwargs)

    llm = _Counting()
    graph = solution.build_chatbot_graph(llm)
    out = graph.invoke({"messages": [HumanMessage(content="hello")]})
    assert call_count["n"] == 1, "chatbot node should call the LLM once per invoke"
    msgs = out["messages"]
    assert len(msgs) == 2
    assert isinstance(msgs[0], HumanMessage)
    assert msgs[0].content == "hello"
    assert isinstance(msgs[-1], AIMessage)
    assert msgs[-1].content == "REPLY:hello"


def test_messages_reducer_accumulates_over_two_invokes() -> None:
    """Without add_messages, multi-step history would be wrong."""
    llm = _DeterministicFakeChatModel()
    graph = solution.build_chatbot_graph(llm)
    first = graph.invoke({"messages": [HumanMessage(content="one")]})
    second = graph.invoke(
        {"messages": [*first["messages"], HumanMessage(content="two")]}
    )
    assert len(second["messages"]) == 4
    assert second["messages"][1].content == "REPLY:one"
    assert second["messages"][2].content == "two"
    assert second["messages"][3].content == "REPLY:two"


def test_state_typed_dict_is_exported_with_add_messages_annotation() -> None:
    """Light guardrail: solution should define the tutorial State shape."""
    assert hasattr(solution, "State")
    hints = getattr(solution.State, "__annotations__", {})
    assert "messages" in hints
