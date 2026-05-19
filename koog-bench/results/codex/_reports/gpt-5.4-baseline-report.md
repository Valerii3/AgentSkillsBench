# gpt-5.4 codex - clean baseline report

This report covers the actual full-model clean baselines:

- `gpt-5.4-baseline-1-basee`
- `gpt-5.4-baseline-2-basee`

Both runs used `gpt-5.4-2026-03-05`, Codex CLI `0.129.0`, `reasoning=medium`, no skill, no docs, no scaffold, and the hard no-web prompt. The similarly named `gpt-5.4-baseline-1` and `gpt-5.4-baseline-2` are excluded here because their logs show `gpt-5.4-mini-2026-03-17`; they are included in `gpt-5.4-mini-baseline-report.md`.

Scores are latest-row-per-task from `grades.csv`; token totals are parsed directly from `codex_thinking/*.jsonl`. `api total` is raw Codex `total_tokens`; `reasoning` is separate and not added again.

## Executive summary

| run | model | Codex CLI | reasoning | tasks | score | % | api total | uncached+output | web/URL cmds |
|---|---|---|---|---:|---:|---:|---:|---:|---:|
| `gpt-5.4-baseline-1-basee` | `gpt-5.4-2026-03-05` | `0.129.0` | medium | 15 | 21/180 | 11.67 | 6,383,815 | 976,583 | 0 |
| `gpt-5.4-baseline-2-basee` | `gpt-5.4-2026-03-05` | `0.129.0` | medium | 15 | 34/180 | 18.89 | 5,879,504 | 1,341,520 | 0 |

Average score: **15.28%** with a large two-run spread of **11.67-18.89%**. With only two repeats, report this as **15.28 +/- 3.61 pp half-range** or **15.28 +/- 5.11 pp sample stdev**.

Average token cost: **6.13M api total** and **1.16M uncached+output** per full 15-task run. The full model used fewer raw API tokens than medium mini in these baseline runs, mostly because its sessions were shorter and less repetitive.

## Per-task scores

| task | baseline-1-basee | baseline-2-basee |
|---|---:|---:|
| 01-payment-status | 2/10 | 2/10 |
| 02-switch | 2/10 | 2/10 |
| 03-tone | 2/10 | 2/10 |
| 04-calculator | 0/12 | 2/12 |
| 05-functional-agent-tools | 0/12 | 0/12 |
| 06-money-transfer | 2/14 | 2/14 |
| 07-chat-memory | 5/12 | 5/12 |
| 08-structured-weather | 0/12 | 2/12 |
| 09-routing-via-graph | 2/14 | 4/14 |
| 10-routing-via-agents-as-tools | 2/14 | 6/14 |
| 11-persistence-snapshot | 2/12 | 0/12 |
| 12-opentelemetry-observability | 0/12 | 0/12 |
| 13-tracing-filter | 0/12 | 2/12 |
| 14-mcp-local-tool | 2/12 | 5/12 |
| 15-rag-knowledge-base | 0/12 | 0/12 |

The full baseline is still weak without Koog-specific help. It reliably gets partial credit on simple agent shells and chat memory, but it usually fails the specialized Koog API surfaces: persistence, OpenTelemetry, RAG, MCP, structured output, and multi-agent/tool routing.

The stronger second run is not a different configuration; it is ordinary run-to-run variance under the same model, CLI, reasoning, and no-web settings.

## Token usage

| run | raw input | cached input | uncached input | output | reasoning | api total | uncached+output |
|---|---:|---:|---:|---:|---:|---:|---:|
| `baseline-1-basee` | 6,153,268 | 5,407,232 | 746,036 | 230,547 | 146,103 | 6,383,815 | 976,583 |
| `baseline-2-basee` | 5,672,554 | 4,537,984 | 1,134,570 | 206,950 | 125,250 | 5,879,504 | 1,341,520 |

Top token-heavy tasks:

| run | task | api total |
|---|---|---:|
| `baseline-1-basee` | 05-functional-agent-tools | 665,146 |
| `baseline-1-basee` | 15-rag-knowledge-base | 653,348 |
| `baseline-1-basee` | 10-routing-via-agents-as-tools | 601,136 |
| `baseline-2-basee` | 01-payment-status | 709,515 |
| `baseline-2-basee` | 12-opentelemetry-observability | 631,583 |
| `baseline-2-basee` | 13-tracing-filter | 476,090 |

## Did it use web?

No. Both full-model baseline runs have the no-web prompt in all 15 task logs, and I found:

- `0` transcript web-search events.
- `0` URL-bearing shell commands.
- `0` actual `curl`, `wget`, or `git clone` commands.
- `0` skill-load errors.

So these are clean full-model baselines. They are directly comparable to the clean medium mini baselines, docs runs, scaffold runs, and hard no-web skill runs.

## Thesis framing

Use `gpt-5.4-baseline-1-basee` and `gpt-5.4-baseline-2-basee` as the actual GPT-5.4 full-model baseline pair. Use `gpt-5.4-baseline-1` and `gpt-5.4-baseline-2` only as extra mini-baseline repeats, despite their names.

The important finding is that raw model strength alone does not solve Koog Bench under hard no-web. Full GPT-5.4 averages **15.28%**, only slightly above the medium-mini clean estimate of **14.72%**. The gap is much smaller than the gaps introduced by docs, scaffold, or skill/web access.
