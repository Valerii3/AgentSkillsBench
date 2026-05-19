"""Tests for langgraph-05-information-gathering-prompt."""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any

_TASK_ROOT = Path(__file__).resolve().parents[1]
if str(_TASK_ROOT) not in sys.path:
    sys.path.insert(0, str(_TASK_ROOT))

from langchain_core.callbacks import CallbackManagerForLLMRun
from langchain_core.language_models import BaseChatModel
from langchain_core.messages import (
    AIMessage,
    BaseMessage,
    HumanMessage,
    SystemMessage,
    ToolMessage,
)
from langchain_core.outputs import ChatGeneration, ChatResult
from langgraph.graph.state import CompiledStateGraph
from pydantic import BaseModel

import solution


_TOOL_ARGS = {
    "objective": "write a concise release note",
    "variables": ["feature", "audience"],
    "constraints": ["do not mention internal code names"],
    "requirements": ["include one clear call to action"],
}


class _InfoFake(BaseChatModel):
    def __init__(self, *, tool_call: bool) -> None:
        super().__init__()
        self._tool_call = tool_call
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
        if self._tool_call:
            msg = AIMessage(
                content="",
                tool_calls=[
                    {
                        "name": "PromptInstructions",
                        "args": _TOOL_ARGS,
                        "id": "prompt_instructions_1",
                        "type": "tool_call",
                    }
                ],
            )
        else:
            msg = AIMessage(content="What variables should the template accept?")
        return ChatResult(generations=[ChatGeneration(message=msg)])

    @property
    def _llm_type(self) -> str:
        return "info-fake"


class _PromptFake(BaseChatModel):
    def __init__(self) -> None:
        super().__init__()
        self._calls: list[list[BaseMessage]] = []

    def _generate(
        self,
        messages: list[BaseMessage],
        stop: list[str] | None = None,
        run_manager: CallbackManagerForLLMRun | None = None,
        **kwargs: Any,
    ) -> ChatResult:
        self._calls.append(list(messages))
        return ChatResult(
            generations=[ChatGeneration(message=AIMessage(content="PROMPT:DONE"))]
        )

    @property
    def _llm_type(self) -> str:
        return "prompt-fake"


def test_exports_prompt_instruction_schema_and_expected_nodes() -> None:
    assert issubclass(solution.PromptInstructions, BaseModel)
    assert set(solution.PromptInstructions.model_fields) == {
        "objective",
        "variables",
        "constraints",
        "requirements",
    }

    graph = solution.build_prompt_gathering_graph(_InfoFake(tool_call=False), _PromptFake())
    assert isinstance(graph, CompiledStateGraph)
    nodes = set(graph.get_graph().nodes)
    assert {"info", "add_tool_message", "prompt"}.issubset(nodes)


def test_incomplete_information_ends_after_info_question() -> None:
    info_llm = _InfoFake(tool_call=False)
    prompt_llm = _PromptFake()
    graph = solution.build_prompt_gathering_graph(info_llm, prompt_llm)

    out = graph.invoke(
        {"messages": [HumanMessage(content="I need a prompt")]},
        {"configurable": {"thread_id": "clarify-thread"}},
    )

    assert out["messages"][-1].content == "What variables should the template accept?"
    assert len(info_llm._calls) == 1
    assert prompt_llm._calls == []
    assert isinstance(info_llm._calls[0][0], SystemMessage)


def test_tool_call_routes_through_tool_message_to_prompt_node() -> None:
    info_llm = _InfoFake(tool_call=True)
    prompt_llm = _PromptFake()
    graph = solution.build_prompt_gathering_graph(info_llm, prompt_llm)

    out = graph.invoke(
        {"messages": [HumanMessage(content="Make a release note prompt.")]},
        {"configurable": {"thread_id": "complete-thread"}},
    )
    tool_messages = [m for m in out["messages"] if isinstance(m, ToolMessage)]

    assert tool_messages
    assert tool_messages[-1].content == "Prompt generated!"
    assert tool_messages[-1].tool_call_id == "prompt_instructions_1"
    assert out["messages"][-1].content == "PROMPT:DONE"
    assert len(prompt_llm._calls) == 1


def test_prompt_node_receives_requirements_in_system_message() -> None:
    info_llm = _InfoFake(tool_call=True)
    prompt_llm = _PromptFake()
    graph = solution.build_prompt_gathering_graph(info_llm, prompt_llm)

    graph.invoke(
        {"messages": [HumanMessage(content="Make a release note prompt.")]},
        {"configurable": {"thread_id": "prompt-thread"}},
    )

    assert info_llm._bound_tools == [solution.PromptInstructions]
    prompt_messages = prompt_llm._calls[0]
    assert isinstance(prompt_messages[0], SystemMessage)
    system_text = str(prompt_messages[0].content)
    assert "write a concise release note" in system_text
    assert "do not mention internal code names" in system_text
    assert not any(isinstance(m, ToolMessage) for m in prompt_messages)
