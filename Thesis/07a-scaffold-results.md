# Scaffold Condition (Clean Runs)

The scaffold condition pairs each Codex agent with a preinstalled `koog-gen`
CLI and a short skill that tells the agent the generator exists, how to invoke
it, and which flags it accepts. No external network access is allowed: the
agent cannot `npx`, `curl`, run a web search, or pull Maven sources. The only
source of Koog-specific knowledge available to the agent is what `koog-gen`
itself emits when called.

The scaffold setup evolved during the experiment, so we report only the four
runs that share an identical clean configuration: same no-web prompt, same
Codex `0.130.0`, and direct invocation of the preinstalled `koog-gen` rather
than `npx`. These are `gpt-5.4-with-scaffold-2` and
`gpt-5.4-with-scaffold-3` for the full model, and
`gpt-5.4-mini-with-scaffold-1` and `gpt-5.4-mini-with-scaffold-2` for the
mini model. Older scaffold runs are excluded because they conflate the
generator's effect with Maven downloads, `npx` package installs, or web
search.

## Results

| Model         | Score (mean $\pm$ half-spread) | Uncached input + output (mean $\pm$ half-spread) |
|---------------|-------------------------------:|-------------------------------------------------:|
| gpt-5.4       | $34.4\% \pm 7.2$ pp            | $858\text{k} \pm 72\text{k}$                     |
| gpt-5.4-mini  | $25.3\% \pm 3.6$ pp            | $1\,388\text{k} \pm 22\text{k}$                  |

Each row is the mean of two independent runs across all 15 evaluated Koog
tasks (180 points total); the $\pm$ value is half the spread between the two
runs, used here as a coarse stability indicator rather than as a confidence
interval. Token counts are uncached input plus output, computed directly from
the Codex transcripts (raw `input_tokens` minus `cached_input_tokens`, plus
`output_tokens`).

The full model reaches $34.4\%$ on average and the mini model reaches
$25.3\%$. Both improve substantially over their respective clean baselines
($15.28\%$ and $14.72\%$), confirming that the scaffold provides usable
information about the framework. The scaffold condition is also the cheapest
of all augmented conditions on this benchmark, by a wide margin on the full
model: $858$k tokens against $1.50$M for the local-documentation drop and
$3.77$M for the GPT skill plus docs/API condition.

## How `koog-gen` Was Used

Across the four clean runs, the agent invoked the generator on average
roughly three to four times per task (full-model: $57/15 = 3.8$ and
$53/15 = 3.5$ direct calls per task in the two replicates; mini-model: $3.7$
and $3.7$). The first invocation in nearly every task is `koog-gen --help`,
which the agent uses to discover the available flags. The agent then issues
one scaffold-generating call with a concrete combination of flags
(`--agent`, `--tools`, `--features`, and so on), inspects the emitted files,
and typically calls `koog-gen` again with adjusted flags to produce a second
variant -- for example, switching the agent type from `GRAPH` to one that
uses annotation-based tools, or adding a `CHAT_MEMORY` or `TRACING` feature.

The pattern is not "generate once and edit." It is "generate, read, then
re-generate to see what a different combination would look like." The
scaffold therefore acts as a structured query interface into the framework:
each generator call gives the agent a concrete code snippet for a specific
configuration, and the agent uses repeated calls to triangulate the right
combination for the task. This explains both the moderate accuracy lift and
the low token cost: the agent does not have to read a documentation page or
inspect a Maven artifact to find a valid API shape -- it can ask the
generator to produce one.

The same pattern also explains the scaffold's main limitation. Repeated
generator calls do not, by themselves, fix task-specific logic: routing
decisions, structured-output schemas, persistence semantics, MCP wiring,
and RAG retrieval all require reasoning on top of whatever `koog-gen`
emits. This is visible in the per-task scores reported earlier (Table~3
in the scaffold-condition source report): structural tasks such as
`02-switch`, `11-persistence-snapshot`, and `14-mcp-local-tool` score well,
while tasks that depend on framework-specific behavior beyond boilerplate --
`08-structured-weather`, `10-routing-via-agents-as-tools`, and
`15-rag-knowledge-base` -- score poorly even with the generator in the loop.