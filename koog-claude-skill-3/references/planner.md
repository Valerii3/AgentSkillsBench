# PLANNER agents

Use PLANNER when the user primarily needs plan-first behavior rather than direct tool execution or custom graph control.

## Variants

| Variant | Use when |
|---|---|
| **PLANNER_SIMPLE** | The agent should produce a plan once and then execute or present it. |
| **PLANNER_CRITIC** | The plan should be reviewed, criticized, scored, revised, or compared before execution. |

## When to choose

- User asks for a planner, task decomposition, step-by-step execution, or plan generation.
- The plan itself is central to the result.
- The user wants self-critique, validation, replanning, or quality checks.

## Shape

```kotlin
// simple planner: plan -> execute/present
// critic planner: plan -> critique -> revise -> execute/present
```

## Guidance

- Use PLANNER_SIMPLE for straightforward decomposition.
- Use PLANNER_CRITIC when failure cost is high, constraints are complex, or the user explicitly asks for review.
- Do not add tools or features by default in planner templates unless the user explicitly requests them.
- If the plan needs external actions or repeated tool loops, consider BASIC with tools or GRAPH instead.
