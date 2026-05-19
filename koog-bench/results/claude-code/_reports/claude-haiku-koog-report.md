# Claude Haiku Koog Bench report

This report covers the four Claude Code Koog runs on `claude-haiku-4-5-20251001` in Claude Code `2.1.123`:

- `baseline-r1` — clean baseline, no skill exposed
- `haiku-baseline` — replicate of the clean baseline
- `skill-r1` — Koog skill exposed via Claude Code's native skill mechanism
- `haiku-with-skill` — replicate of the skill condition

Scores exclude `00-demo`, so the comparable benchmark total is 15 tasks and 180 points. The two baseline runs and the two skill runs use the same configuration; reporting both lets us average over per-run stochasticity rather than rely on a single trial. Token totals are parsed with `scripts/analyze_tokens.py`. For Claude Code this uses the persistent `~/.claude/projects` JSONL when present and falls back to `tmp_claude.out.jsonl` otherwise.

Token comparison needs one caveat: the two baseline runs have persistent project logs, while the two skill runs only have `tmp_claude.out.jsonl`. In the skill runs, stream-json `output_tokens` are implausibly tiny despite large tool inputs, so `uncached + output = input_tokens + cache_creation_input_tokens + output_tokens` is useful as a recorded metric but should not be interpreted as a clean billing-equivalent cost. The most reliable cross-condition signal is therefore prompt-side behavior: cache creation, cache reads, number of assistant turns, and tool-call mix.

## Executive summary

| run | condition | score | % | recorded uncached+output | cache read | Skill calls | WebSearch/WebFetch | external fetch cmds |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `baseline-r1`        | baseline | 12/180 | 6.67 | 1,432,051 | 38,426,346 | 0 | 0 | 0 |
| `haiku-baseline`     | baseline |  6/180 | 3.33 | 1,415,235 | 36,586,182 | 0 | 0 | 0 |
| `skill-r1`           | skill    | 15/180 | 8.33 |   970,848 | 27,605,511 | 8 | 0 | 0 |
| `haiku-with-skill`   | skill    | 10/180 | 5.56 | 1,029,964 | 24,691,591 | 4 | 0 | 0 |

**Averaged condition results (n=2 each):**

| Condition | Score | % | recorded uncached+output | cache read | Skill calls/run |
|---|---:|---:|---:|---:|---:|
| Claude Haiku baseline (avg of 2) | 9/180 | **5.00%** | 1,423,643 | 37,506,264 | 0 |
| Claude Haiku + Koog skill (avg of 2) | 12.5/180 | **6.95%** | 1,000,406 | 26,148,551 | 6 |

The Koog skill gives a small positive delta for Claude Haiku averaged across the replicates: **+1.95 pp** (range +1.67 pp to +2.23 pp). It is a real native-skill comparison because both skill runs list `koog` in the Claude Code init event and call the `Skill` tool in 4–8 of 15 evaluated tasks. The skill also reduces cache-read/context-replay tokens by roughly 30% in the recorded logs, mainly by shortening the interaction and replacing repeated shell probing with skill discovery plus structured file-glob discovery.

The absolute score is still low. In all four runs, every evaluated task has `check.compiles = 0`, so the points come from partial rubric signals such as using a graph strategy, installing tracing, registering an MCP provider, or matching a required tool pattern. The skill helps the agent choose some patterns, but it does not fix the core issue: Haiku still writes Koog code that usually does not compile against the benchmark API.

## Per-task scores

| task | baseline-r1 | haiku-baseline | skill-r1 | haiku-with-skill |
|---|---:|---:|---:|---:|
| 01-payment-status              | 0/10 | 0/10 | 2/10 | 2/10 |
| 02-switch                       | 0/10 | 0/10 | 0/10 | 0/10 |
| 03-tone                         | 0/10 | 0/10 | 0/10 | 0/10 |
| 04-calculator                   | 0/12 | 0/12 | 2/12 | 0/12 |
| 05-functional-agent-tools       | 0/12 | 0/12 | 0/12 | 0/12 |
| 06-money-transfer               | 0/14 | 0/14 | 0/14 | 0/14 |
| 07-chat-memory                  | 0/12 | 0/12 | 3/12 | 0/12 |
| 08-structured-weather           | 0/12 | 0/12 | 0/12 | 0/12 |
| 09-routing-via-graph            | 4/14 | 2/14 | 2/14 | 2/14 |
| 10-routing-via-agents-as-tools  | 4/14 | 4/14 | 4/14 | 0/14 |
| 11-persistence-snapshot         | 0/12 | 0/12 | 0/12 | 4/12 |
| 12-opentelemetry-observability  | 2/12 | 0/12 | 0/12 | 0/12 |
| 13-tracing-filter               | 2/12 | 0/12 | 0/12 | 0/12 |
| 14-mcp-local-tool               | 0/12 | 0/12 | 2/12 | 2/12 |
| 15-rag-knowledge-base           | 0/12 | 0/12 | 0/12 | 0/12 |

Cross-replicate patterns:

- The skill consistently lifts `01-payment-status` and `14-mcp-local-tool` (both replicates score 2 vs. baseline's 0).
- `07-chat-memory` and `04-calculator` are scored only by `skill-r1`, not its replicate — so those gains are not reproducible.
- `11-persistence-snapshot` flips the other way (only `haiku-with-skill` scored).
- `09-routing-via-graph`, `10-routing-via-agents-as-tools`, `12-opentelemetry-observability`, and `13-tracing-filter` regress from baseline in at least one skill run.

Net: the skill helps simple tool / memory tasks reliably and helps everything else only stochastically.

## Token usage

| run | raw input | cache creation | cache read | output | raw total | recorded uncached+output |
|---|---:|---:|---:|---:|---:|---:|
| `baseline-r1`       |  7,298 |   974,787 | 38,426,346 |   449,966 | 39,858,397 | 1,432,051 |
| `haiku-baseline`    |  6,795 |   937,497 | 36,586,182 |   470,943 | 38,001,417 | 1,415,235 |
| `skill-r1`          |  5,461 |   963,761 | 27,605,511 |     1,626 | 28,576,359 |   970,848 |
| `haiku-with-skill`  |  4,875 | 1,023,526 | 24,691,591 |     1,563 | 25,721,555 | 1,029,964 |

The recorded `uncached + output` metric is lower for both skill runs (~1.00M) than both baseline runs (~1.42M), but this should be treated carefully. Almost all of that apparent decrease comes from `output_tokens`: baseline runs record ~450k-471k output tokens, while skill runs record only ~1.6k output tokens. That near-zero skill output is not plausible given the generated edits and appears to be a stream-json accounting artifact.

The prompt-side picture is different:

- Cache creation is not lower with the skill. Excluding `00-demo`, the two baselines average about 925k cache-creation tokens, while the two skill runs average about 983k.
- Cache read is much lower with the skill. The baselines average about 37.5M cache-read tokens, while the skill runs average about 26.1M.
- Assistant turns are lower with the skill, and Bash probing falls from ~177 calls/run to 15 calls/run.

So the thesis-safe interpretation is: the skill made Claude Haiku's workflow shorter and less shell-probing-heavy, which reduced repeated cached-context reads. Do not claim that the skill clearly reduced true uncached generation cost; the recorded `output_tokens` field is not comparable between the baseline and skill log sources.

## Tool calls

Counts taken from `tmp_claude.out.jsonl` (Claude Code's stream-json dump), to keep `Skill` calls visible across all runs.

| run | Read | Glob | Bash | Edit | Write | Grep | Skill |
|---|---:|---:|---:|---:|---:|---:|---:|
| `baseline-r1`       | 127 |  31 | 182 | 57 | 50 | 1 | 0 |
| `haiku-baseline`    | 124 |  19 | 172 | 66 | 30 | 0 | 0 |
| `skill-r1`          | 112 | 104 |  15 | 51 | 28 | 3 | 8 |
| `haiku-with-skill`  | 127 |  99 |  15 | 38 | 19 | 8 | 4 |

The biggest behavioural change between baseline and skill runs reproduces across both replicates: **Bash falls from ~177 → 15**, **Glob rises from ~25 → ~100**, and the agent starts using `Skill` (4–8 calls per run). The skill run replaces a lot of shell probing with structured discovery, which explains the lower cache-read/context-replay totals.

## Skill usage detail

The `koog` skill is listed in the Claude Code init event for both `skill-r1` and `haiku-with-skill`.

`skill-r1` (8 Skill calls) — invoked in: `01-payment-status`, `03-tone`, `04-calculator`, `06-money-transfer`, `09-routing-via-graph`, `10-routing-via-agents-as-tools`, `14-mcp-local-tool`, `15-rag-knowledge-base`.

`haiku-with-skill` (4 Skill calls) — invoked in: `01-payment-status`, `03-tone`, `10-routing-via-agents-as-tools`, `15-rag-knowledge-base`.

The intersection (4 tasks where both runs invoked the skill) is `01-payment-status`, `03-tone`, `10-routing-via-agents-as-tools`, `15-rag-knowledge-base`. The skill is not called every task; both runs miss `02`, `05`, `08`, `11`, `12`, `13`. Auto-discovery via Claude Code's matcher isn't firing on all 15 tasks — likely because the task instruction phrasing doesn't always match the skill description trigger.

## Network and documentation access

No external access in any run:

- `0` `WebSearch` calls (all four runs).
- `0` `WebFetch` calls (all four runs).
- `0` shell commands containing `curl`, `wget`, `git clone`, HTTP URLs, Maven repository URLs, or GitHub URLs.

The skill vs. baseline comparison is therefore not confounded by Maven artifact downloads or doc-page crawling.

The baselines did run many local shell probes (~170+ Bash calls) including `find ... -name "*.gradle*"`-style file discovery — i.e. trying to learn the API by inspecting the project tree. The skill runs sharply reduce this in favour of `Glob` and `Skill`.

## Thesis framing

Use this result as evidence about *agent–skill interaction* rather than as a strong absolute performance result:

- Claude Code reliably exposes and (sometimes) auto-calls the Koog skill natively.
- The skill reduces shell probing (Bash ~10× lower) and repeated cached-context reads (~30% lower in the recorded logs).
- Be cautious with the apparent `uncached+output` reduction: it is mostly caused by implausibly small `output_tokens` in the skill-run stream-json logs.
- The score improvement averaged across replicates is small: **5.00% → 6.95%**, i.e. **+1.95 pp**.
- The main failure mode remains API accuracy and compilation, not lack of a skill trigger — every evaluated task has `compiles=0` in both conditions.

This mirrors the Codex results: compact skills are useful for steering, but framework-specific coding tasks still need exact API grounding through documentation, examples, scaffold code, or a richer skill.
