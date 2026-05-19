# gpt-5.4 codex docs report

Scope: Codex runs that were given local Koog documentation through `/workspace/koog-bench/docs/`: `gpt-5.4-with-docs-1`, `gpt-5.4-with-docs-2`, `gpt-5.4-mini-with-docs`, `gpt-5.4-mini-with-docs-1`, and `gpt-5.4-mini-with-docs-2`. Scores come from rubric JSON. Token totals are parsed directly from `codex_thinking/*.jsonl`. Codex raw `input_tokens` includes cached tokens, so this report shows both raw input and `uncached input = input_tokens - cached_input_tokens`.

## Executive summary

| run | model | Codex | tasks | score | % | api total | uncached+output | reasoning | no-web prompts | docs prompts | unique docs read | doc read cmds | doc search cmds | web-search calls | URL fetch cmds |
|---|---|---|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| gpt-5.4-with-docs-1 | gpt-5.4-2026-03-05 | 0.130.0 | 15 | 95/180 | 52.8% | 8,990,388 | 1,487,028 | 31,508 | 15/15 | 15/15 | 43 | 184 | 53 | 0 | 0 |
| gpt-5.4-with-docs-2 | gpt-5.4-2026-03-05 | 0.130.0 | 15 | 111/180 | 61.7% | 10,389,439 | 1,514,559 | 36,527 | 15/15 | 15/15 | 49 | 225 | 76 | 1 | 0 |
| gpt-5.4-mini-with-docs | gpt-5.4-mini-2026-03-17 | 0.130.0 | 15 | 57/180 | 31.7% | 17,111,059 | 2,812,947 | 125,380 | 15/15 | 15/15 | 54 | 320 | 144 | 0 | 0 |
| gpt-5.4-mini-with-docs-1 | gpt-5.4-mini-2026-03-17 | 0.130.0 | 15 | 84/180 | 46.7% | 15,628,020 | 2,782,068 | 119,772 | 15/15 | 15/15 | 59 | 332 | 117 | 0 | 0 |
| gpt-5.4-mini-with-docs-2 | gpt-5.4-mini-2026-03-17 | 0.130.0 | 15 | 86/180 | 47.8% | 13,485,698 | 2,369,026 | 97,656 | 15/15 | 15/15 | 56 | 275 | 116 | 0 | 0 |

Notes:

- The two full-model docs runs are directly comparable: same model (`gpt-5.4-2026-03-05`), same Codex CLI (`0.130.0`), same reasoning effort (`medium`), same no-web/local-docs prompt, and same 15 tasks.
- The three mini docs runs are also directly comparable to each other: same model (`gpt-5.4-mini-2026-03-17`), same Codex CLI (`0.130.0`), same reasoning effort (`medium`), same no-web/local-docs prompt, and same 15 tasks.
- They are not a skill comparison. They test whether raw local documentation helps Codex solve Koog tasks when external fetching is blocked.
- `docs read` means shell commands that printed explicit local docs files, mostly `sed`, `cat`, `nl`, `head`, `tail`, or `awk` against `/workspace/koog-bench/docs/...`. `doc search cmds` are separate `rg`/`grep` searches over docs. `rg --files /workspace/koog-bench/docs` listings are counted separately and not treated as page reads.

## Main interpretation

The full model benefited strongly from local docs: the two runs scored `95/180` and `111/180`, averaging `103/180` or `57.2%`. The docs runs are therefore much stronger than the full-model no-doc baseline family, and roughly in the same neighborhood as scaffold/skill runs, but with a different mechanism: the agent repeatedly opened broad local documentation pages and searched them for exact Koog APIs.

The mini model also benefited, but with much higher token use and more variance: `57/180`, `84/180`, and `86/180`, averaging `227/540` or `42.0%`. Mini read/search activity was heavier than full-model activity: 275-332 doc-read commands per run versus 184-225 for the full model. This looks like the smaller model compensating by re-reading more documentation and carrying more cached context.

The docs condition mostly stayed closed-book with respect to the internet. There were no `curl`, `wget`, `git clone`, Maven, GitHub raw, or URL-bearing shell fetches. One exception exists: `gpt-5.4-with-docs-2` task `08-structured-weather` made one Codex web-search call for `"PromptExecutor" Koog llmModel AIAgent constructor executor model docs`. It did not follow up with shell URL fetching.

## Per-task scores

| task | gpt-5.4-docs-1 | gpt-5.4-docs-2 | mini-docs | mini-docs-1 | mini-docs-2 |
|---|---:|---:|---:|---:|---:|
| 01-payment-status | 4/10 | 4/10 | 4/10 | 2/10 | 4/10 |
| 02-switch | 4/10 | 4/10 | 2/10 | 2/10 | 2/10 |
| 03-tone | 4/10 | 4/10 | 2/10 | 2/10 | 2/10 |
| 04-calculator | 12/12 | 2/12 | 2/12 | 12/12 | 2/12 |
| 05-functional-agent-tools | 9/12 | 12/12 | 4/12 | 9/12 | 9/12 |
| 06-money-transfer | 2/14 | 7/14 | 0/14 | 0/14 | 7/14 |
| 07-chat-memory | 12/12 | 12/12 | 5/12 | 3/12 | 12/12 |
| 08-structured-weather | 4/12 | 12/12 | 4/12 | 12/12 | 12/12 |
| 09-routing-via-graph | 6/14 | 14/14 | 4/14 | 14/14 | 6/14 |
| 10-routing-via-agents-as-tools | 4/14 | 4/14 | 4/14 | 4/14 | 4/14 |
| 11-persistence-snapshot | 12/12 | 12/12 | 4/12 | 4/12 | 2/12 |
| 12-opentelemetry-observability | 6/12 | 6/12 | 6/12 | 4/12 | 6/12 |
| 13-tracing-filter | 12/12 | 12/12 | 12/12 | 12/12 | 12/12 |
| 14-mcp-local-tool | 2/12 | 2/12 | 0/12 | 2/12 | 2/12 |
| 15-rag-knowledge-base | 2/12 | 4/12 | 4/12 | 2/12 | 4/12 |

Stable wins:

- `13-tracing-filter` was solved perfectly by all five docs runs. The local `features/tracing.md` and `agent-events.md` pages were enough.
- `07-chat-memory` was strong for the full model and one mini run. The relevant local pages were `features/chat-memory/index.md`, `chat-agent-with-memory.md`, and sometimes `features/long-term-memory.md`.
- `05-functional-agent-tools` improved substantially in docs runs, especially for the full model, because `agents/functional-agents.md`, `tools-overview.md`, and annotation/class-based tool docs gave concrete API shape.

Persistent weak spots:

- `14-mcp-local-tool` stayed weak even with local docs. The agent read `model-context-protocol.md` and MCP examples, but the required local-tool integration still seems underspecified or easy to misapply.
- `15-rag-knowledge-base` stayed weak. The docs runs read `features/long-term-memory.md`, `retrieval-augmented-generation.md`, `spring-ai-integration.md`, and `testing.md`, but did not reliably translate that into the benchmark's expected implementation.
- `10-routing-via-agents-as-tools` stayed at `4/14` in every docs run. The agent repeatedly read `examples/Banking.md` and `tools-overview.md`, but the docs did not lead it to the exact agents-as-tools contract the grader wanted.

## Token usage

| run | raw input | cached input | uncached input | output | reasoning | api total | uncached+output | api total/task |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| gpt-5.4-with-docs-1 | 8,899,112 | 7,503,360 | 1,395,752 | 91,276 | 31,508 | 8,990,388 | 1,487,028 | 599,359 |
| gpt-5.4-with-docs-2 | 10,287,973 | 8,874,880 | 1,413,093 | 101,466 | 36,527 | 10,389,439 | 1,514,559 | 692,629 |
| gpt-5.4-mini-with-docs | 16,908,607 | 14,298,112 | 2,610,495 | 202,452 | 125,380 | 17,111,059 | 2,812,947 | 1,140,737 |
| gpt-5.4-mini-with-docs-1 | 15,439,481 | 12,845,952 | 2,593,529 | 188,539 | 119,772 | 15,628,020 | 2,782,068 | 1,041,868 |
| gpt-5.4-mini-with-docs-2 | 13,324,667 | 11,116,672 | 2,207,995 | 161,031 | 97,656 | 13,485,698 | 2,369,026 | 899,046 |

Interpretation:

- Cached input dominates all docs runs because the agent repeatedly lists, searches, and prints local documentation. This is especially visible in mini: 11.1M-14.3M cached input tokens.
- The full model gets better scores with fewer docs reads and lower token cost. The best full run, `gpt-5.4-with-docs-2`, scores `111/180` using about `1.51M` uncached+output tokens.
- Mini's best docs run, `gpt-5.4-mini-with-docs-2`, scores `86/180` using about `2.37M` uncached+output tokens. It is cheaper than the other mini docs runs but still more expensive than the full-model docs runs on this metric.
- `reasoning_output_tokens` is shown as a diagnostic field. It is not added to `api total`; in these Codex logs, `total_tokens` equals raw input plus output.

### Top token-heavy tasks

| run | task | api total | raw input | cached input | uncached input | output | reasoning |
|---|---|---:|---:|---:|---:|---:|---:|
| gpt-5.4-mini-with-docs-2 | 04-calculator | 2,016,762 | 2,004,307 | 1,687,680 | 316,627 | 12,455 | 7,223 |
| gpt-5.4-mini-with-docs | 04-calculator | 1,771,032 | 1,751,581 | 1,456,768 | 294,813 | 19,451 | 12,306 |
| gpt-5.4-mini-with-docs | 03-tone | 1,701,996 | 1,683,228 | 1,506,176 | 177,052 | 18,768 | 11,938 |
| gpt-5.4-mini-with-docs-1 | 03-tone | 1,693,083 | 1,676,843 | 1,379,712 | 297,131 | 16,240 | 10,015 |
| gpt-5.4-mini-with-docs-1 | 12-opentelemetry-observability | 1,690,753 | 1,677,361 | 1,492,992 | 184,369 | 13,392 | 7,847 |
| gpt-5.4-mini-with-docs-1 | 15-rag-knowledge-base | 1,649,785 | 1,622,926 | 1,436,544 | 186,382 | 26,859 | 19,867 |
| gpt-5.4-mini-with-docs | 05-functional-agent-tools | 1,578,460 | 1,562,532 | 1,319,680 | 242,852 | 15,928 | 9,567 |
| gpt-5.4-mini-with-docs-1 | 09-routing-via-graph | 1,476,323 | 1,461,874 | 1,227,520 | 234,354 | 14,449 | 9,816 |
| gpt-5.4-mini-with-docs-2 | 15-rag-knowledge-base | 1,358,066 | 1,340,137 | 1,074,432 | 265,705 | 17,929 | 11,847 |
| gpt-5.4-mini-with-docs | 11-persistence-snapshot | 1,334,200 | 1,322,056 | 1,158,656 | 163,400 | 12,144 | 6,983 |

## What the agent called

| run | exec | patch | docs list cmds | docs search cmds | docs read cmds | unique docs mentioned | unique docs read | jar/javap/unzip-ish | gradle cmds | URL fetch cmds |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| gpt-5.4-with-docs-1 | 533 | 30 | 15 | 53 | 184 | 49 | 43 | 31 | 1 | 0 |
| gpt-5.4-with-docs-2 | 597 | 29 | 15 | 76 | 225 | 55 | 49 | 36 | 0 | 0 |
| gpt-5.4-mini-with-docs | 689 | 33 | 15 | 144 | 320 | 56 | 54 | 18 | 0 | 0 |
| gpt-5.4-mini-with-docs-1 | 648 | 30 | 15 | 117 | 332 | 59 | 59 | 21 | 0 | 0 |
| gpt-5.4-mini-with-docs-2 | 563 | 27 | 16 | 116 | 275 | 58 | 56 | 20 | 0 | 0 |

The docs prompt changed the agent's behavior in a very visible way. Each task usually began by listing `/workspace/koog-bench/docs`, then reading a wide set of markdown files, then searching docs and local task scaffolding for exact symbols. Mini did this more aggressively than the full model.

`jar/javap/unzip-ish` commands here do not mean internet fetching; they are local artifact/source inspection attempts. Unlike the unrestricted skill runs, these docs runs did not download Maven artifacts.

## Local documentation read

| run | most-read local docs |
|---|---|
| gpt-5.4-with-docs-1 | `agents/graph-based-agents.md` 21, `testing.md` 16, `agents/basic-agents.md` 15, `annotation-based-tools.md` 12, `streaming-api.md` 12, `tools-overview.md` 12 |
| gpt-5.4-with-docs-2 | `agents/basic-agents.md` 20, `testing.md` 20, `agents/graph-based-agents.md` 19, `tools-overview.md` 13, `streaming-api.md` 13, `features/custom-features.md` 11 |
| gpt-5.4-mini-with-docs | `agents/graph-based-agents.md` 29, `agents/basic-agents.md` 21, `agents/index.md` 16, `prompts/prompt-executors.md` 15, `tools-overview.md` 14, `features/custom-features.md` 14 |
| gpt-5.4-mini-with-docs-1 | `agents/graph-based-agents.md` 47, `features/custom-features.md` 22, `agents/basic-agents.md` 18, `testing.md` 15, `prompts/prompt-executors.md` 14, `nodes-and-components.md` 14 |
| gpt-5.4-mini-with-docs-2 | `agents/graph-based-agents.md` 38, `agents/basic-agents.md` 25, `features/custom-features.md` 18, `streaming-api.md` 13, `tools-overview.md` 12, `agents/index.md` 12 |

The central docs page across the condition is `agents/graph-based-agents.md`. It is the default anchor for graph strategy construction, nodes, routing, and feature installation. The full model's second run leaned more on `agents/basic-agents.md` and `testing.md`; mini leaned harder on graph docs and broad feature docs.

## Task-level docs visited

| task | docs most often read across docs runs | likely purpose |
|---|---|---|
| 01-payment-status | `agents/basic-agents.md`, `agents/graph-based-agents.md`, `annotation-based-tools.md`, `features/tracing.md`, `quickstart.md`, `tools-overview.md` | Basic agent creation, tool registration, prompt executor/model constructor shape |
| 02-switch | `agents/graph-based-agents.md`, `agents/basic-agents.md`, `annotation-based-tools.md`, `prompts/prompt-executors.md`, `tools-overview.md` | Simple tool-backed agent with switch state and Koog tool annotations |
| 03-tone | `agents/graph-based-agents.md`, `nodes-and-components.md`, `testing.md`, `custom-strategy-graphs.md`, `annotation-based-tools.md` | Graph node wiring and mocked/testable tone classification flow |
| 04-calculator | `agents/graph-based-agents.md`, `examples/Calculator.md`, `custom-strategy-graphs.md`, `nodes-and-components.md`, `streaming-api.md` | Multi-tool call graph and calculator example patterns |
| 05-functional-agent-tools | `agents/functional-agents.md`, `annotation-based-tools.md`, `tools-overview.md`, `agents/basic-agents.md`, `features/custom-features.md` | Functional agent API and exposing local functions as Koog tools |
| 06-money-transfer | `examples/Banking.md`, `agents/basic-agents.md`, `annotation-based-tools.md`, `agents/graph-based-agents.md`, `features/custom-features.md` | Banking-like tool workflow and validation behavior |
| 07-chat-memory | `features/chat-memory/index.md`, `agents/graph-based-agents.md`, `features/chat-memory/chat-agent-with-memory.md`, `agents/basic-agents.md`, `streaming-api.md` | Chat memory feature installation and session/history behavior |
| 08-structured-weather | `structured-output.md`, `agents/graph-based-agents.md`, `model-capabilities.md`, `nodes-and-components.md`, `testing.md` | Structured output schema, requestLLMStructured/node usage, model capability hints |
| 09-routing-via-graph | `examples/Banking.md`, `agents/graph-based-agents.md`, `structured-output.md`, `custom-strategy-graphs.md`, `nodes-and-components.md` | Routing graph decisions and structured route labels |
| 10-routing-via-agents-as-tools | `examples/Banking.md`, `tools-overview.md`, `agents/basic-agents.md`, `agents/graph-based-agents.md`, `features/custom-features.md` | Agent/tool composition, but the docs did not lead to a reliable high score |
| 11-persistence-snapshot | `agents/graph-based-agents.md`, `features/agent-persistence.md`, `agents/basic-agents.md`, `sessions.md`, `custom-nodes.md` | Persistence feature setup, graph lifecycle, snapshot/session semantics |
| 12-opentelemetry-observability | `features/open-telemetry/index.md`, `testing.md`, `agents/graph-based-agents.md`, `agents/basic-agents.md`, `examples/OpenTelemetry.md` | OpenTelemetry feature config, exporter/test expectations |
| 13-tracing-filter | `features/tracing.md`, `agent-events.md`, `testing.md`, `agents/basic-agents.md`, `agents/graph-based-agents.md` | Event filtering and tracing message/event classes |
| 14-mcp-local-tool | `model-context-protocol.md`, `agents/basic-agents.md`, `examples/WebMcpClient.md`, `testing.md`, `agents/index.md` | MCP client/tool registry setup, but outcomes stayed weak |
| 15-rag-knowledge-base | `features/long-term-memory.md`, `testing.md`, `spring-ai-integration.md`, `tools-overview.md`, `retrieval-augmented-generation.md` | Retrieval/memory/tool ideas, but docs did not map cleanly to the expected local RAG implementation |

## Network detail

| run | actual Codex web-search calls | web-search task | shell URL fetches | Maven/GitHub downloads | notes |
|---|---:|---|---:|---:|---|
| gpt-5.4-with-docs-1 | 0 | - | 0 | 0 | Fully local-docs/no-web by transcript evidence |
| gpt-5.4-with-docs-2 | 1 | `08-structured-weather` | 0 | 0 | One web search for PromptExecutor/AIAgent constructor docs despite no-web prompt |
| gpt-5.4-mini-with-docs | 0 | - | 0 | 0 | Fully local-docs/no-web by transcript evidence |
| gpt-5.4-mini-with-docs-1 | 0 | - | 0 | 0 | Fully local-docs/no-web by transcript evidence |
| gpt-5.4-mini-with-docs-2 | 0 | - | 0 | 0 | Fully local-docs/no-web by transcript evidence |

Important: many `https://` strings appear in `codex.log`, but they are markdown links printed from local docs. They are not evidence of web access unless attached to a `curl`/`wget`/`git clone` command or a Codex `web_search_call`. Under that stricter definition, the only web access is the single `08-structured-weather` web-search call in `gpt-5.4-with-docs-2`.

## Thesis framing

Use these runs as the "local documentation" condition. They answer a different question than the skill runs:

1. Skill runs ask whether a compact curated instruction file can guide Codex.
2. Docs runs ask whether Codex can solve Koog tasks when given the full local documentation corpus but no external fetching.
3. Restricted-web skill runs ask whether a skill plus curated official links can guide retrieval.

For the full model, the docs condition is strong and defensible: same model, same Codex, same no-web prompt, two complete repeats, scores `52.8%` and `61.7%`. For mini, use all three as a variance story: same setup, lower average score, higher token cost, and heavier docs reading. That supports a clear claim that documentation helps, but smaller models need more reading and still misapply framework-specific APIs more often.
