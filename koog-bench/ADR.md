# Architecture Decision Record — koog-bench

## Context

We need to benchmark coding agents (Codex, Claude Code, Gemini-CLI, …) on their
ability to generate Koog-based Kotlin code from a natural-language `instruction.md`.

Naïve approach (diff against a golden file) does not work because:

- LLM outputs are non-deterministic in surface form.
- Many valid Koog solutions exist for any given task (graph vs functional strategy,
  `AIAgent` constructor vs `strategy {}` + `AIAgentConfig`, etc.).
- Grading must be cheap, reproducible, and offline.

## Decision

**Grade behaviorally with mocked LLMs.**

Each task ships with:

1. `instruction.md` — the only file shown to the candidate agent.
2. `solution/` — a hidden golden reference (used to sanity-check the harness, not graded).
3. `tests/` — JUnit5 tests that:
   - Reflectively call the candidate's required entry point
     (e.g. `koogbench.task01.AgentKt#buildAgent(PromptExecutor)`).
   - Inject a `getMockExecutor { … }` from `ai.koog:agents-test`.
   - Assert tool-call sequences, tool arguments, side effects on injected state,
     and final agent output.
4. `rubric.yaml` — partial-credit rubric: each check is a Gradle command + point weight.

## Consequences

- Grading is deterministic: variance across runs comes only from the candidate's
  generation, not from the harness.
- Grading is free (no LLM API cost during evaluation).
- The candidate **must** parameterize its agent with a `PromptExecutor`.
  This is the key non-negotiable contract — it's spelled out in every `instruction.md`.
- Skills measured: tool definition, `ToolRegistry` wiring, strategy/feature selection,
  structured output, multi-subgraph composition. Skills **not** measured: prompt
  engineering quality (because the LLM is mocked).

## Trade-offs we accept

- A candidate could "cheat" by detecting the test harness and special-casing it.
  Mitigation: tests use a wide variety of inputs, partial matches, and side-effect
  assertions; a special-case shortcut would require reimplementing the tools.
- Some tasks (e.g. structured-output) require the candidate to define the schema
  exactly as our test expects. We pin schemas in `instruction.md`.

## Rejected alternatives

- **End-to-end with real LLMs.** Too expensive, non-deterministic, hides framework-skill
  signal under prompt-engineering noise.
- **AST diff against golden code.** Too brittle: rejects valid alternative implementations.
- **LLM-as-judge.** Expensive and adds another non-deterministic layer.
