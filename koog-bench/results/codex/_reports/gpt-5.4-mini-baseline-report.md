# gpt-5.4-mini codex - clean baseline report

Aggregates no-skill, no-docs, no-scaffold, no-web Codex baselines that actually ran on `gpt-5.4-mini-2026-03-17`. This report now includes the two misleadingly named `gpt-5.4-baseline-1` and `gpt-5.4-baseline-2` runs, because their `grades.csv` and `codex.log` headers confirm they used the mini model.

Scores are latest-row-per-task from `grades.csv`; token totals are parsed directly from the last cumulative `token_count.info.total_token_usage` event in each `codex_thinking/*.jsonl`. `api total` is Codex raw `total_tokens`; `reasoning` is reported separately and is not added again.

## Executive summary

| run | model in logs | Codex CLI | reasoning | tasks | score | % | api total | uncached+output | web/URL cmds | notes |
|---|---|---|---|---|---|---:|---:|---:|---:|---|
| `gpt-5.4-mini-clean0baseline-l1` | `gpt-5.4-mini-2026-03-17` | `0.129.0` | low | 15 | 9/180 | 5.00 | 3,254,839 | 493,111 | 0 | labelled low run |
| `gpt-5.4-mini-clean0baseline-m1` | `gpt-5.4-mini-2026-03-17` | `0.129.0` | medium | 15 | 29/180 | 16.11 | 8,965,567 | 1,380,031 | 0 | labelled medium run |
| `gpt-5.4-mini-clean0baseline-m2` | `gpt-5.4-mini-2026-03-17` | `0.129.0` | medium | 15 | 21/180 | 11.67 | 9,452,287 | 1,601,535 | 0 | labelled medium run |
| `g5.4mini-clean-baseline` | `gpt-5.4-mini-2026-03-17` | `0.128.0`/`0.129.0` | none/medium | 15 | 25/180 | 13.89 | 11,552,020 | 1,819,924 | 0 | mixed old + backfill |
| `gpt-5.4-baseline-1` | `gpt-5.4-mini-2026-03-17` | `0.129.0` | medium | 15 | 31/180 | 17.22 | 8,688,848 | 1,413,200 | 0 | name says gpt-5.4, model is mini |
| `gpt-5.4-baseline-2` | `gpt-5.4-mini-2026-03-17` | `0.129.0` | medium | 15 | 25/180 | 13.89 | 9,728,372 | 1,520,244 | 0 | name says gpt-5.4, model is mini |

## Averages

- Original 3 labelled runs (`l1`, `m1`, `m2`): mean **10.93%**, sample stdev **5.59 pp**.
- Medium mini runs only (`m1`, `m2`, mislabeled `baseline-1`, mislabeled `baseline-2`): mean **14.72%**, sample stdev **2.46 pp**. This is the best thesis estimate for clean mini baseline performance.
- All six mini-compatible runs: mean **12.96%**. This is useful descriptively, but it mixes low, medium, and the older mixed `g5.4mini-clean-baseline` run.
- Medium mini average token cost: **9.21M api total** and **1.48M uncached+output** per 15-task run.

The two mislabeled runs stabilize the medium baseline: before adding them, medium was `29/180` and `21/180`; after adding them, medium is `29/180`, `21/180`, `31/180`, `25/180`. That gives a tighter and more defensible mean of `26.5/180`.

### About `g5.4mini-clean-baseline`

The raw `grades.csv` for `g5.4mini-clean-baseline` includes duplicate rows from an interrupted early pass. Keeping the latest row per task gives **25/180**, not the raw sum. It is still excluded from the medium-only average because most tasks were run with `reasoning=none`, while the later backfill used `reasoning=medium`.

## Per-task scores

| task | l1 | m1 | m2 | g5.4mini | baseline-1 | baseline-2 |
|---|---:|---:|---:|---:|---:|---:|
| 01-payment-status | 0/10 | 0/10 | 0/10 | 2/10 | 2/10 | 0/10 |
| 02-switch | 0/10 | 0/10 | 2/10 | 2/10 | 2/10 | 0/10 |
| 03-tone | 0/10 | 2/10 | 0/10 | 2/10 | 2/10 | 2/10 |
| 04-calculator | 0/12 | 2/12 | 0/12 | 0/12 | 0/12 | 0/12 |
| 05-functional-agent-tools | 0/12 | 2/12 | 0/12 | 0/12 | 0/12 | 2/12 |
| 06-money-transfer | 0/14 | 2/14 | 0/14 | 2/14 | 2/14 | 2/14 |
| 07-chat-memory | 3/12 | 5/12 | 5/12 | 5/12 | 5/12 | 5/12 |
| 08-structured-weather | 0/12 | 2/12 | 0/12 | 2/12 | 0/12 | 2/12 |
| 09-routing-via-graph | 2/14 | 2/14 | 2/14 | 2/14 | 4/14 | 2/14 |
| 10-routing-via-agents-as-tools | 4/14 | 6/14 | 4/14 | 4/14 | 4/14 | 6/14 |
| 11-persistence-snapshot | 0/12 | 2/12 | 2/12 | 2/12 | 2/12 | 2/12 |
| 12-opentelemetry-observability | 0/12 | 0/12 | 2/12 | 0/12 | 2/12 | 0/12 |
| 13-tracing-filter | 0/12 | 2/12 | 2/12 | 2/12 | 2/12 | 2/12 |
| 14-mcp-local-tool | 0/12 | 0/12 | 0/12 | 0/12 | 2/12 | 0/12 |
| 15-rag-knowledge-base | 0/12 | 2/12 | 2/12 | 0/12 | 2/12 | 0/12 |

Most reliable mini-baseline tasks:

- `07-chat-memory`: scored in all six runs, usually `5/12`.
- `10-routing-via-agents-as-tools`: scored in all six runs, usually `4/14` or `6/14`.
- `09-routing-via-graph`: scored in all six runs, usually low partial credit.

Tasks that remain weak for mini without docs/skills/scaffold:

- `04-calculator`, `14-mcp-local-tool`, and `15-rag-knowledge-base` are mostly zero or near-zero.
- `01-payment-status` and `02-switch` are not robust despite being small; the agent often compiles but misses required tool/strategy behavior.

## Token usage

| run | raw input | cached input | uncached input | output | reasoning | api total | uncached+output |
|---|---:|---:|---:|---:|---:|---:|---:|
| `l1` | 3,191,267 | 2,761,728 | 429,539 | 63,572 | 25,142 | 3,254,839 | 493,111 |
| `m1` | 8,602,757 | 7,585,536 | 1,017,221 | 362,810 | 261,623 | 8,965,567 | 1,380,031 |
| `m2` | 9,057,771 | 7,850,752 | 1,207,019 | 394,516 | 285,368 | 9,452,287 | 1,601,535 |
| `g5.4mini` | 11,103,465 | 9,732,096 | 1,371,369 | 448,555 | 322,865 | 11,552,020 | 1,819,924 |
| `baseline-1` | 8,323,282 | 7,275,648 | 1,047,634 | 365,566 | 266,234 | 8,688,848 | 1,413,200 |
| `baseline-2` | 9,307,197 | 8,208,128 | 1,099,069 | 421,175 | 312,232 | 9,728,372 | 1,520,244 |

The stable medium mini estimate is about **9.21M api total tokens** per run. Cached input dominates, so thesis token accounting should avoid treating `input_tokens` as fully billable fresh context. `uncached+output` is the cleaner comparison metric here: medium mini averages **1.48M** per full run.

## Did it use web?

No. All six mini-compatible runs have the no-web prompt in every task log, and I found:

- `0` transcript web-search events.
- `0` URL-bearing shell commands.
- `0` actual `curl`, `wget`, or `git clone` commands.
- `0` skill-load errors.

So these are clean baselines: no skill, no docs, no scaffold, and no external web fetches. The only correction is naming: `gpt-5.4-baseline-1` and `gpt-5.4-baseline-2` are not full-model baselines; they are additional medium-reasoning mini baselines.

## Reproducibility notes

- Model: `gpt-5.4-mini-2026-03-17` for all six rows.
- Codex CLI: `0.129.0` for the clean labelled/mislabeled May 10 runs; `g5.4mini-clean-baseline` mixes `0.128.0` with a later `0.129.0` backfill.
- Claude Code is pinned to `2.1.123` in `koog-bench/scripts/Dockerfile`.
- Codex CLI is not pinned in the Dockerfile; the captured `codex.log` banner is the reliable source for the actual CLI version.
