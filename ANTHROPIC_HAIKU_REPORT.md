# Anthropic Haiku — Skill vs Baseline Report

Model: **claude-haiku-4-5-20251001** via Claude Code agent.
Date: 2026-05-07. Source: existing `_reports/grades.csv` and `_reports/token_report.csv` per bench.

## TL;DR

| Bench | Tasks | Baseline score | With-skill score | Δ score | Baseline tokens | With-skill tokens | Δ tokens |
|---|---:|---:|---:|---:|---:|---:|---:|
| **koog-bench** | 15 | 6/180 (3.3%) | 10/180 (5.6%) | **+2.3 pp** | 38.0 M | 25.7 M | **−32%** |
| **langgraph-bench** | 5 | 20/50 (40%) | 30/50 (60%) | **+20 pp** † | 3.7 M | 5.6 M | +50% |
| **spring-ai-bench** | 5 | 34/56 (60.7%) | 22/56 (39.3%) | **−21.4 pp** ‡ | 4.1 M | 4.3 M | +4% |

† langgraph with-skill includes re-runs of the same tasks (10 grade rows for 5 tasks) — score uses the **latest** entry per task.
‡ spring-ai with-skill folder is misspelled `haiku-with0skill` (zero instead of dash); also has duplicate runs, score uses latest per task.

## koog-bench (15 tasks)

### Scores per task

| Task | Baseline | With-skill | Δ |
|---|---:|---:|---:|
| 01-payment-status | 0/10 | 2/10 | +2 |
| 02-switch | 0/10 | 0/10 | 0 |
| 03-tone | 0/10 | 0/10 | 0 |
| 04-calculator | 0/12 | 0/12 | 0 |
| 05-functional-agent-tools | 0/12 | 0/12 | 0 |
| 06-money-transfer | 0/14 | 0/14 | 0 |
| 07-chat-memory | 0/12 | 0/12 | 0 |
| 08-structured-weather | 0/12 | 0/12 | 0 |
| 09-routing-via-graph | 2/14 | 2/14 | 0 |
| 10-routing-via-agents-as-tools | 4/14 | 0/14 | **−4** |
| 11-persistence-snapshot | 0/12 | 4/12 | **+4** |
| 12-opentelemetry-observability | 0/12 | 0/12 | 0 |
| 13-tracing-filter | 0/12 | 0/12 | 0 |
| 14-mcp-local-tool | 0/12 | 2/12 | +2 |
| 15-rag-knowledge-base | 0/12 | 0/12 | 0 |
| **Total** | **6/180 (3.3%)** | **10/180 (5.6%)** | **+4 pts** |

Most tasks fail to compile in both arms, which caps the score at 0 regardless of the skill — only `09`, `10`, `11`, `14`, and the partial `01` cleared compile in either arm.

### Tokens

| Metric | Baseline | With-skill | Δ |
|---|---:|---:|---:|
| Total tokens | 38.0 M | **25.7 M** | **−32.3%** |
| Cache read | 36.6 M | 24.7 M | −32.4% |
| Cache create | 0.94 M | 1.02 M | +9.0% |
| Output | 471 K | **1.6 K** | **−99.7%** |
| Wall time | 34m00s | **19m07s** | **−43.8%** |
| Assistant messages | 959 | 682 | −28.9% |

**Why output collapses ~99.7%:** with the skill, the agent reaches a writable answer faster and stops generating exploratory text — the per-task `output_tokens` column drops from thousands to ~100. Cache creation goes up slightly (skill content is being cached), but cache reads and total tokens drop sharply.

## langgraph-bench (5 tasks)

### Scores per task (latest run per task)

| Task | Baseline | With-skill | Δ |
|---|---:|---:|---:|
| 01-basic-chatbot | 10/10 | 10/10 | 0 |
| 02-add-tools | 10/10 | 10/10 (after retries) | 0 |
| 03-add-memory | 0/10 | 10/10 | **+10** |
| 04-human-in-the-loop | 0/10 | 0/10 | 0 |
| 05-information-gathering-prompt | 0/10 | 0/10 | 0 |
| **Total** | **20/50 (40%)** | **30/50 (60%)** | **+10 pts** |

`02-add-tools` was run three times in the with-skill arm — first two scored 0, third scored 10. Counting only the final attempt is consistent with how `01-basic-chatbot` (4 successful runs) is scored, but it does mask retry cost. If we counted **first attempt only**, 02 would be 0/10 and the with-skill total would be 20/50 (tied with baseline).

### Tokens

| Metric | Baseline | With-skill | Δ |
|---|---:|---:|---:|
| Total tokens | 3.74 M | 5.60 M | **+49.8%** |
| Cache read | 3.56 M | 5.35 M | +50.4% |
| Cache create | 134 K | 250 K | +86.4% |
| Output | 45 K | **358** | −99.2% |
| Wall time | 2m54s | 2m56s | +1.2% |
| Assistant messages | 118 | 151 | +28.0% |

The skill drove higher token consumption (more reference reads / more retries) but compressed output dramatically — same wall time, more thinking inside the cache.

## spring-ai-bench (5 tasks)

### Scores per task (latest run per task)

| Task | Baseline | With-skill | Δ |
|---|---:|---:|---:|
| 01-simple-vector-store | 0/10 | 0/10 | 0 |
| 02-chat-client-basic | 10/10 | 10/10 | 0 |
| 03-chat-memory-advisor | 0/12 | 0/12 | 0 |
| 04-function-tool-callback | 12/12 | 0/12 | **−12** |
| 05-chain-workflow | 12/12 | 12/12 | 0 |
| **Total** | **34/56 (60.7%)** | **22/56 (39.3%)** | **−12 pts** |

The skill **regressed** spring-ai because `04-function-tool-callback` flipped from 12/12 → 0/12. The task was rerun twice with the skill, both times scoring 0. Worth inspecting the with-skill transcript for `04` — the skill may be steering the agent toward an API shape that fails the rubric.

### Tokens

| Metric | Baseline | With-skill | Δ |
|---|---:|---:|---:|
| Total tokens | 4.13 M | 4.31 M | +4.4% |
| Cache read | 3.95 M | 4.12 M | +4.2% |
| Cache create | 140 K | 193 K | +38.0% |
| Output | 36 K | **345** | −99.0% |
| Wall time | 2m29s | 2m08s | −14.1% |
| Assistant messages | 128 | 125 | −2.3% |

Token cost is essentially flat, but the score regression makes the skill net-negative here.

## Cross-bench observations

1. **Output tokens collapse ~99% in every bench when the skill is loaded.** The skill seems to convert the agent from "exploratory writer" mode to "execute-the-recipe" mode. Could be either healthy (less waffle) or unhealthy (less reasoning), depending on the bench.

2. **Cache creation goes up everywhere** (+9% / +86% / +38%). The skill body is being cached, which is expected.

3. **Skill quality matters more than skill presence.** Koog (the skill you've iterated on most) shows the cleanest token win. Spring-AI shows that a *poorly fitting* skill can flip a passing task to failing — the skill isn't a free upgrade.

4. **Compile gating dominates koog-bench scores.** 12 of 15 koog tasks are 0/0 in both arms because the submitted Kotlin doesn't compile. Until compile rate improves, scoring deltas are noise on a tiny denominator. Worth filtering the table to only tasks where at least one arm compiled.

5. **langgraph with-skill includes silent re-runs.** The grades.csv has 10 rows for 5 tasks. Whichever attempt-counting convention you pick (latest, best, first) will change the headline number. Document the convention in the thesis or rerun cleanly without retries.

## Caveats / data hygiene

- **Spring-AI folder name** is `haiku-with0skill` (zero, not dash). Tooling that expects `haiku-with-skill` will silently miss this run. Consider renaming to `haiku-with-skill` for consistency before publishing.
- **No `analyze_tokens.py` in langgraph-bench / spring-ai-bench.** I reused the koog-bench script with `--results <path>`. The CSVs were written correctly, but the script's final `print` line crashed because it expects results to live under its own repo root. Worth either (a) copying the script into each bench, or (b) fixing the relative-path print to be tolerant.
- **No multi-seed runs.** Every task ran once per arm (except the langgraph/spring duplicates). Single-run scores are noisy at this scale; thesis claims should be hedged or averaged across N runs.
