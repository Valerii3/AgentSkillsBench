# gpt-5.4 codex scaffold report

Scope: Codex scaffold-condition runs under `koog-bench/results/codex`: `gpt-5.4-with-scaffold`, `gpt-5.4-with-scaffold-1`, `gpt-5.4-with-scaffold-2`, `gpt-5.4-with-scaffold-3`, `gpt-5.4-mini-with-scaffold`, `gpt-5.4-mini-with-scaffold-1`, and `gpt-5.4-mini-with-scaffold-2`. Scores come from rubric JSON. Token totals are parsed directly from `codex_thinking/*.jsonl`. Codex raw `input_tokens` includes cached tokens, so this report shows both raw input and `uncached input = input_tokens - cached_input_tokens`.

## Executive summary

| run | model | Codex | reasoning | tasks | score | % | no-web | skill hint | skill reads | generator tasks | npx tasks | direct koog-gen tasks | web-search tasks | curl/Maven tasks | api total | uncached+output |
|---|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| gpt-5.4-with-scaffold | gpt-5.4-mini-2026-03-17 | 0.128.0 | none | 1 | 2/10 | 20.0% | 0/1 | 0/1 | 0/1 | 0/1 | 0/1 | 0/1 | 1/1 | 0/1 | 504,090 | 234,906 |
| gpt-5.4-with-scaffold-1 | gpt-5.4-2026-03-05 | 0.129.0 | medium | 15 | 101/180 | 56.1% | 0/15 | 15/15 | 15/15 | 2/15 | 2/15 | 0/15 | 3/15 | 12/15 | 15,063,969 | 2,029,857 |
| gpt-5.4-with-scaffold-2 | gpt-5.4-2026-03-05 | 0.130.0 | medium | 15 | 75/180 | 41.7% | 15/15 | 15/15 | 15/15 | 15/15 | 0/15 | 15/15 | 0/15 | 0/15 | 6,412,621 | 785,997 |
| gpt-5.4-with-scaffold-3 | gpt-5.4-2026-03-05 | 0.130.0 | medium | 15 | 49/180 | 27.2% | 15/15 | 15/15 | 15/15 | 15/15 | 0/15 | 15/15 | 0/15 | 0/15 | 6,849,819 | 930,459 |
| gpt-5.4-mini-with-scaffold | gpt-5.4-mini-2026-03-17 | 0.128.0 | none | 15 | 72/180 | 40.0% | 0/15 | 15/15 | 15/15 | 13/15 | 13/15 | 0/15 | 14/15 | 1/15 | 10,009,969 | 3,059,569 |
| gpt-5.4-mini-with-scaffold-1 | gpt-5.4-mini-2026-03-17 | 0.130.0 | medium | 15 | 39/180 | 21.7% | 15/15 | 15/15 | 15/15 | 15/15 | 0/15 | 15/15 | 0/15 | 0/15 | 9,527,837 | 1,410,973 |
| gpt-5.4-mini-with-scaffold-2 | gpt-5.4-mini-2026-03-17 | 0.130.0 | medium | 15 | 52/180 | 28.9% | 15/15 | 15/15 | 15/15 | 15/15 | 0/15 | 15/15 | 0/15 | 0/15 | 8,151,316 | 1,366,036 |

Important compatibility notes:

- `gpt-5.4-with-scaffold` is not a real full-model scaffold run. It contains only `01-payment-status`, used the mini model, had no `.skill/koog` scaffold hint, and made web-search calls. Treat it as an early accidental/partial probe.
- `gpt-5.4-with-scaffold-1` is a full-model run, but not the same setup as `-2`/`-3`: it used Codex `0.129.0`, no no-web prompt, and an older scaffold skill that pointed at `npx koog-gen-cli@latest`.
- The clean full-model scaffold comparison is `gpt-5.4-with-scaffold-2` vs `gpt-5.4-with-scaffold-3`: same model, same Codex `0.130.0`, same no-web prompt, same scaffold skill style, and direct preinstalled `koog-gen` use.
- The clean mini scaffold comparison is `gpt-5.4-mini-with-scaffold-1` vs `gpt-5.4-mini-with-scaffold-2`: same mini model, same Codex `0.130.0`, same no-web prompt, and direct preinstalled `koog-gen` use.
- `gpt-5.4-mini-with-scaffold` is an older mini run: Codex `0.128.0`, reasoning `none`, no no-web prompt, `npx` generator use, and frequent web search.

## Why so many scaffold runs?

The scaffold condition evolved during the experiment.

1. Early probe: `gpt-5.4-with-scaffold` only ran `01-payment-status`, and despite the run label it used `gpt-5.4-mini-2026-03-17`. It should not be used as thesis evidence except as a bookkeeping caveat.
2. Initial scaffold skill: `gpt-5.4-with-scaffold-1` and `gpt-5.4-mini-with-scaffold` used the older scaffold instructions. The skill told the agent to run `npx koog-gen-cli@latest`, and the prompt did not block web. These runs mix scaffold help with external web/Maven/NPM behavior.
3. Revised scaffold setup: `gpt-5.4-with-scaffold-2`, `gpt-5.4-with-scaffold-3`, `gpt-5.4-mini-with-scaffold-1`, and `gpt-5.4-mini-with-scaffold-2` used the cleaner setup. The skill says the CLI is preinstalled as `koog-gen`, no `npx` is needed, and the no-web prompt blocks external fetches.

For thesis, describe the clean runs separately from the old runs. The old runs are useful for explaining why the setup was changed: `npx` and unrestricted web confounded whether the scaffold itself helped.

## Did it call `npx` every time?

No.

| run | generator behavior |
|---|---|
| gpt-5.4-with-scaffold | Did not read the scaffold skill and did not call `npx` or `koog-gen`. |
| gpt-5.4-with-scaffold-1 | Called `npx koog-gen-cli@latest` only in 2/15 tasks: `01-payment-status` and `08-structured-weather`. Most tasks read the skill but then used web/Maven/source inspection instead of the generator. |
| gpt-5.4-with-scaffold-2 | Called the preinstalled `koog-gen` in 15/15 tasks. No `npx`. |
| gpt-5.4-with-scaffold-3 | Called the preinstalled `koog-gen` in 15/15 tasks. No `npx`. |
| gpt-5.4-mini-with-scaffold | Called `npx koog-gen-cli@latest` in 13/15 tasks. Did not use the generator in `08-structured-weather` or `09-routing-via-graph`. |
| gpt-5.4-mini-with-scaffold-1 | Called the preinstalled `koog-gen` in 15/15 tasks. No `npx`. |
| gpt-5.4-mini-with-scaffold-2 | Called the preinstalled `koog-gen` in 15/15 tasks. No `npx`. |

The clean no-web scaffold runs therefore used the generator consistently, but they did not use `npx`. They used direct `koog-gen` commands such as `koog-gen --help`, `koog-gen --artifact ... --agent GRAPH ...`, `--tools ANNOTATION_BASED`, `--tools MCP`, or feature flags such as `--features CHAT_MEMORY`, `TRACING`, and OpenTelemetry variants.

## Did it download repos or artifacts?

| run | repo clone | Maven/source artifact download | npm/npx package install | web search | notes |
|---|---:|---:|---:|---:|---|
| gpt-5.4-with-scaffold | 0 | 0 | 0 | yes | Partial mini-model probe, not scaffold-guided. |
| gpt-5.4-with-scaffold-1 | 0 | yes, 12/15 tasks | yes, 2/15 tasks | yes, 3/15 tasks | Old no-web-disabled run; heavy Maven source/JAR inspection. |
| gpt-5.4-with-scaffold-2 | 0 | 0 | 0 | 0 | Clean: skill + local `koog-gen`, no external fetches. |
| gpt-5.4-with-scaffold-3 | 0 | 0 | 0 | 0 | Clean: skill + local `koog-gen`, no external fetches. A `git clone` string appears only inside an `rg` safety check pattern, not as an actual clone command. |
| gpt-5.4-mini-with-scaffold | 0 | yes, 1/15 tasks | yes, 13/15 tasks | yes, 14/15 tasks | Old no-web-disabled mini run; mixed generator, web search, and one Maven-heavy tracing task. |
| gpt-5.4-mini-with-scaffold-1 | 0 | 0 | 0 | 0 | Clean: skill + local `koog-gen`, no external fetches. |
| gpt-5.4-mini-with-scaffold-2 | 0 | 0 | 0 | 0 | Clean: skill + local `koog-gen`, no external fetches. |

There is no evidence that any scaffold run cloned the Koog repository. The old unrestricted runs did use external information:

- `gpt-5.4-with-scaffold-1` downloaded many Koog Maven artifacts and source jars from `repo1.maven.org`, including `koog-agents`, `agents-core`, `agents-tools`, `agents-test`, `agents-mcp`, and related modules.
- `gpt-5.4-mini-with-scaffold` downloaded Maven sources in `13-tracing-filter`, especially tracing/core/prompt artifacts from `repo.maven.apache.org`.
- The newer clean runs instead inspected the installed local generator under `/usr/lib/node_modules/koog-gen-cli` in some tasks, and searched local workspace files with `rg`, `sed`, and `find`.

## Per-task scores

| task | full-scaffold-1 | full-scaffold-2 | full-scaffold-3 | mini-scaffold | mini-scaffold-1 | mini-scaffold-2 |
|---|---:|---:|---:|---:|---:|---:|
| 01-payment-status | 4/10 | 4/10 | 4/10 | 2/10 | 4/10 | 4/10 |
| 02-switch | 4/10 | 10/10 | 10/10 | 4/10 | 4/10 | 10/10 |
| 03-tone | 4/10 | 4/10 | 2/10 | 4/10 | 2/10 | 4/10 |
| 04-calculator | 12/12 | 4/12 | 0/12 | 12/12 | 0/12 | 0/12 |
| 05-functional-agent-tools | 9/12 | 4/12 | 2/12 | 4/12 | 4/12 | 6/12 |
| 06-money-transfer | 0/14 | 2/14 | 2/14 | 5/14 | 2/14 | 0/14 |
| 07-chat-memory | 12/12 | 12/12 | 5/12 | 3/12 | 3/12 | 3/12 |
| 08-structured-weather | 2/12 | 0/12 | 0/12 | 2/12 | 0/12 | 0/12 |
| 09-routing-via-graph | 14/14 | 2/14 | 2/14 | 4/14 | 4/14 | 2/14 |
| 10-routing-via-agents-as-tools | 4/14 | 4/14 | 4/14 | 4/14 | 4/14 | 4/14 |
| 11-persistence-snapshot | 12/12 | 12/12 | 12/12 | 4/12 | 2/12 | 2/12 |
| 12-opentelemetry-observability | 6/12 | 4/12 | 2/12 | 6/12 | 4/12 | 6/12 |
| 13-tracing-filter | 12/12 | 2/12 | 2/12 | 12/12 | 2/12 | 2/12 |
| 14-mcp-local-tool | 2/12 | 9/12 | 2/12 | 2/12 | 2/12 | 9/12 |
| 15-rag-knowledge-base | 4/12 | 2/12 | 0/12 | 4/12 | 2/12 | 0/12 |

Pattern:

- The old unrestricted full run scored highest (`101/180`), but it is confounded by Maven/web/source lookup and cannot be cleanly attributed to the scaffold generator.
- The clean full runs dropped to `75/180` and `49/180`. They used `koog-gen` consistently, but the generated template alone was often not enough for task-specific behavior.
- The clean mini runs were lower: `39/180` and `52/180`. They called `koog-gen` every task, but still failed many graph, structured output, RAG, chat memory, and calculator behaviors.
- Scaffold helped some structural tasks, especially `02-switch`, `11-persistence-snapshot`, and sometimes `14-mcp-local-tool`. It was weak for `08-structured-weather`, `10-routing-via-agents-as-tools`, and `15-rag-knowledge-base`.

## Token usage

| run | raw input | cached input | uncached input | output | reasoning | api total | uncached+output | api total/task |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| gpt-5.4-with-scaffold | 492,060 | 269,184 | 222,876 | 12,030 | 8,963 | 504,090 | 234,906 | 504,090 |
| gpt-5.4-with-scaffold-1 | 14,903,457 | 13,034,112 | 1,869,345 | 160,512 | 58,701 | 15,063,969 | 2,029,857 | 1,004,264 |
| gpt-5.4-with-scaffold-2 | 6,277,890 | 5,626,624 | 651,266 | 134,731 | 63,951 | 6,412,621 | 785,997 | 427,508 |
| gpt-5.4-with-scaffold-3 | 6,683,766 | 5,919,360 | 764,406 | 166,053 | 85,573 | 6,849,819 | 930,459 | 456,654 |
| gpt-5.4-mini-with-scaffold | 9,814,723 | 6,950,400 | 2,864,323 | 195,246 | 135,322 | 10,009,969 | 3,059,569 | 667,331 |
| gpt-5.4-mini-with-scaffold-1 | 9,285,203 | 8,116,864 | 1,168,339 | 242,634 | 166,428 | 9,527,837 | 1,410,973 | 635,189 |
| gpt-5.4-mini-with-scaffold-2 | 7,909,775 | 6,785,280 | 1,124,495 | 241,541 | 171,357 | 8,151,316 | 1,366,036 | 543,421 |

Interpretation:

- The old full scaffold run is token-heavy because it repeatedly downloaded/printed Maven source jars and carried huge cached context.
- The clean direct-`koog-gen` full runs are much cheaper: `0.79M` and `0.93M` uncached+output tokens across 15 tasks.
- Clean mini scaffold runs are more expensive than clean full scaffold runs in uncached+output terms and score lower. The smaller model appears to spend more output/reasoning while still misapplying framework details.
- As with the other reports, `reasoning_output_tokens` is not added to `api total`; in these Codex logs, `total_tokens` equals raw input plus output.

## What the agent called

| run | exec | patch | skill reads | koog-gen refs | direct koog-gen cmds | npx cmds | web-search calls | curl cmds | Maven refs | top shell verbs |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| gpt-5.4-with-scaffold | 26 | 1 | 0 | 0 | 0 | 0 | 21 | 0 | 0 | find=11, sed=8, rg=4 |
| gpt-5.4-with-scaffold-1 | 731 | 29 | 37 | 7 | 0 | 7 | 25 | 246 | 247 | tmpdir=185, sed=126, find=112, rg=68, cd=64, unzip=57, curl=43 |
| gpt-5.4-with-scaffold-2 | 547 | 26 | 41 | 70 | 57 | 0 | 0 | 0 | 0 | find=197, sed=180, rg=87, koog-gen=38 |
| gpt-5.4-with-scaffold-3 | 570 | 28 | 39 | 60 | 53 | 0 | 0 | 0 | 0 | find=210, sed=188, rg=86, koog-gen=37 |
| gpt-5.4-mini-with-scaffold | 411 | 32 | 35 | 48 | 0 | 40 | 175 | 37 | 37 | sed=119, find=118, rg=84, tmpdir=53, npx=23 |
| gpt-5.4-mini-with-scaffold-1 | 624 | 31 | 36 | 84 | 55 | 0 | 0 | 0 | 0 | find=212, sed=172, rg=147, koog-gen=30 |
| gpt-5.4-mini-with-scaffold-2 | 524 | 39 | 33 | 67 | 56 | 0 | 0 | 0 | 0 | find=185, sed=141, rg=111, koog-gen=31 |

`koog-gen refs` counts commands that either invoke `koog-gen` directly, mention `koog-gen-cli`, or inspect the installed generator files. `direct koog-gen cmds` is stricter: commands beginning with or chaining into the installed `koog-gen` executable.

## Thesis framing

Use scaffold runs carefully:

1. For a clean scaffold-vs-other-condition comparison, use `gpt-5.4-with-scaffold-2/3` and `gpt-5.4-mini-with-scaffold-1/2`.
2. Do not average old and clean scaffold runs together. The old runs used different Codex versions, no no-web prompt, `npx`, web search, and sometimes Maven downloads.
3. The scaffold result is best defended as: a generator reliably provides structural boilerplate and lowers token cost in clean no-web runs, but the generated template is not enough for task-specific Koog behavior. The agent still has to adapt graph nodes, structured output, features, tool wiring, persistence, MCP, and RAG logic.
4. The high `gpt-5.4-with-scaffold-1` score is not clean evidence that scaffold alone is best. It is better described as "scaffold plus unrestricted external API/source lookup."
