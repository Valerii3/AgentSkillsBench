# gpt-5.4 Codex own Koog skill report

Scope: Codex Koog-bench runs using the self-curated Koog skill:

- `os` = own skill, `skills/own/koog`
- `osc` = own skill with the `koog-gen` CLI section, `skills/own2/koog`
- Full model: `gpt-5.4-os-1`, `gpt-5.4-os-2`, `gpt-5.4-osc-1`, `gpt-5.4-osc-2`
- Mini model: `gpt-5.4-mini-os-1`, `gpt-5.4-mini-os-2`, `gpt-5.4-mini-osc-1`, `gpt-5.4-mini-osc-2`

Scores are latest-row-per-task from each run's `_reports/grades.csv`. The headline score excludes `00-demo`, so every score is over the same `01`-`15` task set (`/180`). If a run includes `00-demo`, the demo-inclusive total is shown only as an auxiliary value. Token totals are parsed from `codex_thinking/*.jsonl`. Codex raw `input_tokens` includes cached input, so this report shows `uncached input = input_tokens - cached_input_tokens` and `uncached+output = uncached input + output`.

Definitions used below:

- `skill read`: an explicit command reading `/home/dev/.agents/skills/koog/SKILL.md`. The developer prompt listing the skill is not counted as a read.
- `reference read`: an explicit command touching `/home/dev/.agents/skills/koog/references/*.md`.
- `Koog URL cmd`: shell command containing a `docs.koog.ai` or `api.koog.ai` URL. These are mostly `curl`/API-documentation probes.
- `koog-gen generate`: non-help `koog-gen` generation/probing command. `koog-gen --help` is counted separately.

All eight runs used Codex `0.129.0`. The full runs used `gpt-5.4-2026-03-05`; the mini runs used `gpt-5.4-mini-2026-03-17`. These were web-enabled runs.

## Executive summary

| run | model | tasks present | score, no demo | raw score with demo | api total | uncached+output | skill reads | ref reads | web search | Koog URL cmds | koog-gen generation | npx |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| `gpt-5.4-os-1` | `gpt-5.4` | 16 | 79/180 | 83/184 | 14,966,272 | 2,591,744 | 16/16 tasks | 11 in 8 tasks | 20 calls in 3 tasks | 237 | 0 tasks | 0 |
| `gpt-5.4-os-2` | `gpt-5.4` | 15 | 66/180 | - | 15,228,749 | 2,524,749 | 15/15 tasks | 12 in 8 tasks | 18 calls in 3 tasks | 245 | 0 tasks | 0 |
| `gpt-5.4-osc-1` | `gpt-5.4` | 16 | 71/180 | 75/184 | 17,873,845 | 2,729,397 | 16/16 tasks | 13 in 10 tasks | 51 calls in 5 tasks | 264 | 1 task, 1 successful attempt | 0 |
| `gpt-5.4-osc-2` | `gpt-5.4` | 16 | 72/180 | 76/184 | 16,901,030 | 2,381,478 | 16/16 tasks | 12 in 9 tasks | 22 calls in 3 tasks | 232 | 3 tasks, 4 successful attempts | 0 |
| `gpt-5.4-mini-os-1` | `gpt-5.4-mini` | 16 | 80/180 | 84/184 | 12,335,918 | 2,878,254 | 16/16 tasks | 34 in 10 tasks | 121 calls in 8 tasks | 112 | 0 tasks | 0 |
| `gpt-5.4-mini-os-2` | `gpt-5.4-mini` | 15 | 90/180 | - | 12,738,628 | 3,185,348 | 15/15 tasks | 24 in 10 tasks | 141 calls in 10 tasks | 86 | 0 tasks | 0 |
| `gpt-5.4-mini-osc-1` | `gpt-5.4-mini` | 15 | 79/180 | - | 7,947,215 | 1,374,543 | 14/15 tasks | 21 in 10 tasks | 8 calls in 2 tasks | 24 | 13 tasks, 19 successful attempts | 0 |
| `gpt-5.4-mini-osc-2` | `gpt-5.4-mini` | 15 | 54/180 | - | 7,004,360 | 1,604,680 | 13/15 tasks | 21 in 10 tasks | 68 calls in 7 tasks | 1 | 11 tasks, 14 successful attempts | 0 |

Only `os-1`, `osc-1`, `osc-2`, and `mini-os-1` include `00-demo`. It is excluded from all headline and group totals.

Main findings:

- The own skill description loaded cleanly. There were no skill-load errors, and the agent explicitly opened `SKILL.md` in almost every task.
- The non-CLI own skill (`os`) worked as a pattern-and-links skill. It consistently produced `SKILL.md -> references/docs/search -> patch` workflows.
- The CLI version (`osc`) changed behavior strongly for mini, but only weakly for full `gpt-5.4`. Full `gpt-5.4` often read the CLI instructions but still used broad API/docs probing instead of the generator.
- `npx` was never called. The CLI path was the preinstalled `koog-gen`.
- For mini, adding `koog-gen` reduced token use a lot, but also reduced score: own skill averaged 85/180 across the two mini runs, while own skill + CLI averaged 66.5/180.
- For full `gpt-5.4`, the CLI variant did not materially improve score or token cost: own skill averaged 72.5/180, own skill + CLI averaged 71.5/180 on the no-demo task set.

## Group comparison

| condition | runs | score, no demo | average % | average api total | average uncached+output | behavior |
|---|---|---:|---:|---:|---:|---|
| Full `os` | `gpt-5.4-os-1/2` | 145/360 | 40.3% | 15.10M | 2.56M | Skill read every task; heavy docs/API lookup; no CLI |
| Full `osc` | `gpt-5.4-osc-1/2` | 143/360 | 39.7% | 17.39M | 2.56M | Skill read every task; CLI rarely used; still docs/API-heavy |
| Mini `os` | `gpt-5.4-mini-os-1/2` | 170/360 | 47.2% | 12.54M | 3.03M | Skill read every task; many references and web searches |
| Mini `osc` | `gpt-5.4-mini-osc-1/2` | 133/360 | 36.9% | 7.48M | 1.49M | CLI-first on most tasks; fewer docs curls; lower score |

The mini `osc` runs are the clearest intervention: the CLI was used often, web/API page fetching fell sharply, and token use dropped. But the no-demo score also dropped, so the CLI scaffold changed strategy more than it improved correctness.

## Per-task scores

`00-demo` is shown for traceability only and is excluded from all totals above.

| task | 5.4 os1 | 5.4 os2 | 5.4 osc1 | 5.4 osc2 | mini os1 | mini os2 | mini osc1 | mini osc2 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 00-demo | 4/4 | - | 4/4 | 4/4 | 4/4 | - | - | - |
| 01-payment-status | 4/10 | 4/10 | 2/10 | 4/10 | 4/10 | 4/10 | 4/10 | 4/10 |
| 02-switch | 5/10 | 4/10 | 2/10 | 4/10 | 5/10 | 10/10 | 2/10 | 2/10 |
| 03-tone | 2/10 | 2/10 | 4/10 | 2/10 | 2/10 | 10/10 | 2/10 | 4/10 |
| 04-calculator | 0/12 | 2/12 | 0/12 | 0/12 | 12/12 | 12/12 | 2/12 | 2/12 |
| 05-functional-agent-tools | 4/12 | 12/12 | 4/12 | 9/12 | 4/12 | 12/12 | 12/12 | 4/12 |
| 06-money-transfer | 4/14 | 0/14 | 7/14 | 7/14 | 9/14 | 0/14 | 0/14 | 0/14 |
| 07-chat-memory | 12/12 | 12/12 | 5/12 | 5/12 | 3/12 | 12/12 | 12/12 | 12/12 |
| 08-structured-weather | 2/12 | 2/12 | 2/12 | 2/12 | 2/12 | 2/12 | 2/12 | 2/12 |
| 09-routing-via-graph | 4/14 | 4/14 | 4/14 | 4/14 | 14/14 | 4/14 | 4/14 | 4/14 |
| 10-routing-via-agents-as-tools | 14/14 | 6/14 | 4/14 | 14/14 | 4/14 | 4/14 | 14/14 | 4/14 |
| 11-persistence-snapshot | 12/12 | 2/12 | 12/12 | 4/12 | 4/12 | 4/12 | 4/12 | 2/12 |
| 12-opentelemetry-observability | 6/12 | 6/12 | 4/12 | 6/12 | 6/12 | 12/12 | 10/12 | 6/12 |
| 13-tracing-filter | 2/12 | 2/12 | 12/12 | 4/12 | 2/12 | 2/12 | 2/12 | 2/12 |
| 14-mcp-local-tool | 2/12 | 2/12 | 5/12 | 5/12 | 5/12 | 2/12 | 9/12 | 2/12 |
| 15-rag-knowledge-base | 6/12 | 6/12 | 4/12 | 2/12 | 4/12 | 0/12 | 0/12 | 4/12 |

Notable task-level patterns:

- `08-structured-weather` stayed stuck at 2/12 in all eight own-skill runs. Neither references nor `koog-gen` solved the typed structured-output rubric.
- `07-chat-memory` was strong in full `os` and mini `osc`, but weak in full `osc`. The CLI did not reliably help memory.
- `10-routing-via-agents-as-tools` is high variance: full `os-1`, full `osc-2`, and mini `osc-1` got 14/14, while the paired reruns often got only 4/14 or 6/14.
- Mini `os-2` is the best own-skill run by score at 90/180. It got several simple/mid tasks right without the CLI, but paid the highest uncached+output cost.

## Token usage

| run | raw input | cached input | uncached input | output | reasoning | api total | uncached+output |
|---|---:|---:|---:|---:|---:|---:|---:|
| `gpt-5.4-os-1` | 14,843,654 | 12,374,528 | 2,469,126 | 122,618 | 45,250 | 14,966,272 | 2,591,744 |
| `gpt-5.4-os-2` | 15,109,219 | 12,704,000 | 2,405,219 | 119,530 | 43,342 | 15,228,749 | 2,524,749 |
| `gpt-5.4-osc-1` | 17,744,951 | 15,144,448 | 2,600,503 | 128,894 | 50,812 | 17,873,845 | 2,729,397 |
| `gpt-5.4-osc-2` | 16,779,282 | 14,519,552 | 2,259,730 | 121,748 | 47,519 | 16,901,030 | 2,381,478 |
| `gpt-5.4-mini-os-1` | 12,141,931 | 9,457,664 | 2,684,267 | 193,987 | 132,187 | 12,335,918 | 2,878,254 |
| `gpt-5.4-mini-os-2` | 12,535,624 | 9,553,280 | 2,982,344 | 203,004 | 148,477 | 12,738,628 | 3,185,348 |
| `gpt-5.4-mini-osc-1` | 7,762,840 | 6,572,672 | 1,190,168 | 184,375 | 124,376 | 7,947,215 | 1,374,543 |
| `gpt-5.4-mini-osc-2` | 6,829,211 | 5,399,680 | 1,429,531 | 175,149 | 122,475 | 7,004,360 | 1,604,680 |

Interpretation:

- Full `osc` does not reduce token cost because the full model rarely made `koog-gen` central. It still did broad docs/API exploration.
- Mini `osc` roughly halves uncached+output tokens compared with mini `os`, mostly because it replaced many docs/API fetches with local `koog-gen` scaffolds.
- The token reduction is not a success signal by itself. Mini `osc` is cheaper but less accurate.

## Skill and reference use

| run | tasks reading `SKILL.md` | total `SKILL.md` reads | tasks reading references | total reference reads | most-used references |
|---|---:|---:|---:|---:|---|
| `gpt-5.4-os-1` | 16/16 | 16 | 8 | 11 | `graph.md` 5, `structured-output.md` 2 |
| `gpt-5.4-os-2` | 15/15 | 15 | 8 | 12 | `graph.md` 6, `structured-output.md` 2 |
| `gpt-5.4-osc-1` | 16/16 | 16 | 10 | 13 | `graph.md` 7, `structured-output.md` 2 |
| `gpt-5.4-osc-2` | 16/16 | 16 | 9 | 12 | `graph.md` 6, `structured-output.md` 2 |
| `gpt-5.4-mini-os-1` | 16/16 | 16 | 10 | 34 | `functional.md` 10, `graph.md` 9, `structured-output.md` 5 |
| `gpt-5.4-mini-os-2` | 15/15 | 15 | 10 | 24 | `graph.md` 9, `event-handler.md` 5, `functional.md` 4 |
| `gpt-5.4-mini-osc-1` | 14/15 | 14 | 10 | 21 | `graph.md` 8, `memory.md` 4, `structured-output.md` 3 |
| `gpt-5.4-mini-osc-2` | 13/15 | 13 | 10 | 21 | `graph.md` 9, `functional.md` 3, `memory.md` 3 |

The full model uses the skill in a disciplined way: read `SKILL.md`, then selectively open one or two references for complex tasks. The mini model over-reads references in the `os` condition, especially `functional.md`, `graph.md`, `event-handler.md`, and `structured-output.md`. Adding the CLI reduces this over-reading, but not enough to make the generated code consistently correct.

## Web and docs behavior

| run | web-search tasks | web-search calls | Koog URL shell commands | top pages / purpose |
|---|---:|---:|---:|---|
| `gpt-5.4-os-1` | 3 | 20 | 237 | `api.koog.ai/scripts/pages.json`, `docs.koog.ai/search/search_index.json`, `tools-overview`, `agents`, `AIAgent` API |
| `gpt-5.4-os-2` | 3 | 18 | 245 | `api.koog.ai/scripts/pages.json`, `api.koog.ai/`, `tools-overview`, `agents`, `structured-output` |
| `gpt-5.4-osc-1` | 5 | 51 | 264 | `api.koog.ai/scripts/pages.json`, `api.koog.ai/navigation.html`, `AIAgent`, `GraphAIAgent`, `tools-overview` |
| `gpt-5.4-osc-2` | 3 | 22 | 232 | `api.koog.ai/scripts/pages.json`, `tools-overview`, `agents`, `structured-output`, navigation JSON |
| `gpt-5.4-mini-os-1` | 8 | 121 | 112 | `tools-overview`, `agents`, `structured-output`, graph strategy docs |
| `gpt-5.4-mini-os-2` | 10 | 141 | 86 | `tools-overview`, search index, `AIAgent`, graph-based agents |
| `gpt-5.4-mini-osc-1` | 2 | 8 | 24 | mostly `agents`, `tools-overview`, and selected API pages after scaffolding |
| `gpt-5.4-mini-osc-2` | 7 | 68 | 1 | almost no shell docs fetches; web searches still appear in several tasks |

The pages visited mostly match the skill's routing table:

- Basic/tool tasks: `tools-overview`, `agents`, `basic-agents`, `AIAgent`, `ToolRegistry`, `ToolSet`, `@Tool`, `LLMDescription`.
- Graph/structured tasks: `agents`, graph/custom-strategy docs, `structured-output`, `nodeLLMRequestStructured`, `subgraph`, `forwardTo`.
- Feature tasks: `chat-memory`, `agent-persistence`, `tracing`, `open-telemetry`, `model-context-protocol`, RAG/embeddings pages.
- The repeated `api.koog.ai/scripts/pages.json` and navigation files are documentation index discovery, not task-specific implementation.

## CLI use

| run | `koog-gen --help` | generation tasks | generation attempts | successful attempts | failed attempts | source/probe commands |
|---|---:|---:|---:|---:|---:|---:|
| `gpt-5.4-osc-1` | 2 tasks | 1 | 1 | 1 | 0 | 0 |
| `gpt-5.4-osc-2` | 4 tasks | 3 | 4 | 4 | 0 | 0 |
| `gpt-5.4-mini-osc-1` | 13 tasks | 13 | 21 | 19 | 2 | 14 |
| `gpt-5.4-mini-osc-2` | 12 tasks | 11 | 17 | 14 | 3 | 11 |

No `npx` invocation was found in any own-skill run.

CLI usage by task:

| run | tasks with actual generation |
|---|---|
| `gpt-5.4-osc-1` | `01-payment-status` |
| `gpt-5.4-osc-2` | `03-tone`, `04-calculator`, `08-structured-weather` |
| `gpt-5.4-mini-osc-1` | `01-payment-status`, `03-tone`, `04-calculator`, `05-functional-agent-tools`, `06-money-transfer`, `07-chat-memory`, `08-structured-weather`, `09-routing-via-graph`, `10-routing-via-agents-as-tools`, `11-persistence-snapshot`, `13-tracing-filter`, `14-mcp-local-tool`, `15-rag-knowledge-base` |
| `gpt-5.4-mini-osc-2` | `01-payment-status`, `03-tone`, `04-calculator`, `06-money-transfer`, `07-chat-memory`, `08-structured-weather`, `09-routing-via-graph`, `10-routing-via-agents-as-tools`, `11-persistence-snapshot`, `13-tracing-filter`, `15-rag-knowledge-base` |

Generation command patterns:

- Basic annotation-tool tasks used `--agent BASIC --tools ANNOTATION_BASED`.
- Graph tasks used `--agent GRAPH`.
- Memory/RAG tasks sometimes used `--features CHAT_MEMORY` or `--features LONG_TERM_MEMORY`.
- Tracing used `--features TRACING`.
- Agents-as-tools tried `--tools AGENT_AS_TOOL`.
- MCP tried `--tools MCP`.

Observed CLI failure modes:

- Some first attempts failed with `ENOENT` because the output directory did not exist. The agent usually retried after `mkdir -p`.
- Mini sometimes generated `OLLAMA` provider skeletons even though the benchmark supplies its own `PromptExecutor`; this created extra edit churn.
- Mini frequently inspected `/usr/lib/node_modules/koog-gen-cli` or `/usr/bin/koog-gen` after generation, which means the CLI became another source to reverse-engineer rather than only a scaffold.

## Typical order of operations

`os` full-model pattern:

1. Read `SKILL.md`.
2. For simple tasks, fetch official docs/API pages such as `tools-overview`, `agents`, `AIAgent`, `ToolRegistry`, and annotation tool pages.
3. For graph/feature tasks, read one relevant reference such as `graph.md`, `memory.md`, `persistence.md`, or `tracing.md`.
4. Apply patch.

Example tasks:

- `gpt-5.4-os-1/01-payment-status`: `SKILL.md -> tools-overview -> agents -> AIAgent/ToolSet API -> patch`.
- `gpt-5.4-os-1/07-chat-memory`: `SKILL.md -> memory.md -> chat-memory docs -> agents docs -> patch`.
- `gpt-5.4-os-1/09-routing-via-graph`: `SKILL.md -> graph.md -> structured-output.md -> web search -> patch`.

`os` mini-model pattern:

1. Read `SKILL.md`.
2. Read multiple references, often more than the task needed.
3. Use web search heavily.
4. Patch from a manually assembled solution.

Example tasks:

- `gpt-5.4-mini-os-1/02-switch`: `SKILL.md -> functional.md -> graph.md -> event-handler.md -> structured-output.md -> memory.md -> tools docs`.
- `gpt-5.4-mini-os-2/14-mcp-local-tool`: `SKILL.md -> functional.md -> graph.md -> event-handler.md -> web search -> patch`.

`osc` full-model pattern:

1. Read `SKILL.md`.
2. Usually continue with references/docs/API pages.
3. Occasionally run `koog-gen --help` or generate a skeleton.
4. Patch manually.

The CLI was not central for full `gpt-5.4`. `osc-1` generated only `01-payment-status`; `osc-2` generated only `03-tone`, `04-calculator`, and `08-structured-weather`.

`osc` mini-model pattern:

1. Read `SKILL.md`.
2. Run `koog-gen --help`.
3. Generate a skeleton for the task.
4. Read targeted references for graph/memory/tracing/structured-output tasks.
5. Patch generated code or replace it.

Example tasks:

- `gpt-5.4-mini-osc-1/01-payment-status`: `SKILL.md -> koog-gen --help -> koog-gen BASIC ANNOTATION_BASED -> patch`.
- `gpt-5.4-mini-osc-1/04-calculator`: `SKILL.md -> graph.md -> koog-gen --help -> koog-gen GRAPH -> docs -> patch`.
- `gpt-5.4-mini-osc-1/11-persistence-snapshot`: `SKILL.md -> persistence.md -> graph.md -> koog-gen GRAPH -> patch -> web search`.
- `gpt-5.4-mini-osc-2/15-rag-knowledge-base`: `SKILL.md -> koog-gen --help -> memory.md -> graph.md -> koog-gen LONG_TERM_MEMORY -> web search -> patch`.

There are also skip cases:

- `gpt-5.4-mini-osc-1/02-switch` went straight to patching without reading the skill.
- `gpt-5.4-mini-osc-2/02-switch` used web search and patching without reading the skill.
- `gpt-5.4-mini-osc-2/14-mcp-local-tool` used web search and patching without reading the skill or CLI.

## Interpretation

The self-curated skill is good at activation. Codex recognized it as relevant and opened it consistently. The description is not the bottleneck.

The non-CLI version is a broad pattern guide plus curated docs links. It encourages the agent to choose annotation tools, graph strategies, feature installation points, and reference files. This produced the best mini score (`gpt-5.4-mini-os-2`, 90/180), but at high token cost because the agent still relied on web searches and official docs.

The CLI version is a real behavioral intervention only for mini. Mini used `koog-gen` in most tasks, which reduced token use and reduced docs crawling. However, the scaffold was too generic for the benchmark rubrics. The agent still had to repair imports, constructor shapes, feature wiring, and task-specific behavior. When it over-trusted the scaffold, score fell.

For full `gpt-5.4`, the CLI section was under-triggered. The model read the skill every task but generally preferred docs/API exploration and manual coding. As a result, `os` and `osc` are nearly tied on score and token cost.

## Thesis-safe conclusions

- Use these runs to argue that a self-curated persona skill can reliably steer Codex into a Koog-aware workflow: the skill was read in almost every task and references were selected by topic.
- Do not claim that adding the CLI improved performance. In this dataset, `osc` did not improve full `gpt-5.4`, and it hurt mini despite reducing token usage.
- The CLI did change the process: fewer docs curls, more local scaffold generation, lower token cost for mini, and a clearer sequence of `SKILL.md -> koog-gen -> patch`.
- The remaining failures are mostly task-specific API/wiring failures, not activation failures. The skill gets opened; the hard part is translating Koog patterns into exact benchmark-compatible code.
