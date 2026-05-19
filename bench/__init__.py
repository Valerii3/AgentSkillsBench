"""Shared evaluation harness for AgentSkillsBench.

Each framework-specific bench (koog-bench/, spring-ai-bench/, langgraph-bench/)
provides a thin `scripts/eval.py` that defines a `FrameworkAdapter` subclass
and calls `bench.cli.main(adapter)`. The orchestration, two-phase Docker
lifecycle, three-channel skill injection, rubric runner, status polling,
JSONL collection, and grades.csv writer all live here.
"""