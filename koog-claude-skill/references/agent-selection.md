# Agent template selection

Use this table before writing code.

| Template | When to use | Koog docs |
|---|---|---|
| **BASIC** | Default. Standard `AIAgent` with optional tools and features such as memory, tracing, persistence, OpenTelemetry, or MCP. | https://docs.koog.ai/agents/basic-agents/ |
| **FUNCTIONAL** | Custom strategy logic written as code; useful when you need ordered subtasks, per-step prompts, or per-step tool limits. Tools allowed. Do not add generator feature flags automatically. | https://docs.koog.ai/agents/functional-agents/ |
| **GRAPH** | Explicit nodes/edges, tool loops, state-machine behavior, visualization, or persistence at graph nodes. Tools allowed. Do not add generator feature flags automatically. | https://docs.koog.ai/agents/graph-based-agents/ |
| **PLANNER_SIMPLE** | One-shot plan-then-execute flow. Use when the user asks for planning but not custom graph logic. No tools/features in this generator unless user explicitly asks. | https://docs.koog.ai/agents/planner-agents/llm-based-planners/ |
| **PLANNER_CRITIC** | Planner with critic/assessment/replanning behavior. Use when the user asks to validate or revise plans. No tools/features in this generator unless user explicitly asks. | https://docs.koog.ai/agents/planner-agents/llm-based-planners/ |

## Heuristics

- Start with **BASIC** for chat assistants, tool-calling agents, simple app automation, and demos.
- Choose **FUNCTIONAL** when the user describes sequential business logic: classify → retrieve → verify → write.
- Choose **GRAPH** when the user says graph, state machine, nodes, edges, checkpoint, resume, or durable workflow.
- Choose **PLANNER_SIMPLE** when the task is mostly decomposition into a plan.
- Choose **PLANNER_CRITIC** when plans need validation, criticism, or replanning.

## Related strategy docs

- Predefined strategies: https://docs.koog.ai/predefined-agent-strategies/
- Nodes and components: https://docs.koog.ai/nodes-and-components/
- GOAP agents: https://docs.koog.ai/agents/planner-agents/goap-agents/
