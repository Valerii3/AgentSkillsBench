# Chapter plan — AgentSkillsBench

Working notes for the benchmark chapter. Not LaTeX yet — we sort the
shape and the story first, then translate the sections we keep.

The chapter currently has a placeholder slot in `02-introduction.tex`:

> Section 4 describes the benchmark methodology, task format, dataset
> construction, and evaluation pipeline.

So the chapter has to cover four things: **why a custom pipeline**,
**task format**, **dataset construction**, **evaluation pipeline**. The
hard question is how to stage them so the reader doesn't lose the thread.

---

## Three open framing decisions (decide first)

### 1. Unify the three benches in the writing? (Recommendation: yes)

We currently have three repos with nearly-identical eval pipelines:

| Bench            | `eval.py` LOC | Build tool | Language | Tasks |
| ---------------- | ------------- | ---------- | -------- | ----- |
| `koog-bench`     | 1391          | Gradle     | Kotlin   | 16    |
| `spring-ai-bench`| 945           | Maven      | Java     | 5     |
| `langgraph-bench`| 914           | pytest     | Python   | 5     |

A diff of `spring-ai-bench/scripts/eval.py` vs `langgraph-bench/scripts/eval.py`
shows the differences fit on roughly 80 lines: image name, workspace
mount path, build-tool command, blocklist hosts, the regex that locates
the submission file, and the per-framework `instruction` preamble.
Everything else — Docker lifecycle, sandbox/grader two-phase split,
sanitised workspace, rubric runner, JSONL collector, `--no-web`,
`--with-skill`, `--with-docs`, run-label segregation, `grades.csv`
schema — is the same code, copy-pasted.

The thesis story is much stronger if we present **one** harness called
*AgentSkillsBench* that is parameterised by a per-framework adapter
(language runtime, build invocation, mocking strategy). The current
state is a story-killer: a reader who flips through three "look how my
pipeline works" sections will wonder if there's a benchmark or just
three tools.

Concretely:

- **In the chapter**: describe the harness once. Frameworks become a
  table of adapter parameters (image, build command, mocking strategy,
  rubric kinds), not three subsections.
- **In the code**: extract a `bench_core/` Python package with the
  shared logic and three thin `adapter.py` shims. We don't need to do
  this to write the chapter, but doing it before submission means the
  thesis matches the repo — important for reproducibility claims.
- **Cost of unification**: one weekend of refactor, real risk of breaking
  the pinned `koog-bench` results we already have. Mitigation: lock the
  current behaviour in golden integration tests *before* refactor.

If we don't unify, the alternative honest framing is: "koog-bench is
the primary benchmark; spring-ai-bench and langgraph-bench are
spin-offs that confirm the harness generalises beyond one framework."
That is defensible but weaker than "one benchmark, three frameworks".

### 2. Where does dataset construction go? (Recommendation: own section)

Dataset construction deserves its own section inside this chapter, not
its own chapter. It's tightly coupled to the format (a task IS its
files), and pulling it into a separate chapter forces forward
references. A good order is:

1. Why a custom pipeline (motivation, ~1 page)
2. Design goals (sandboxing, no grading leakage, deterministic
   scoring, partial credit) (~0.5 page)
3. Task format & framework adapters (~1 page)
4. Dataset construction — how we picked tasks, how we wrote tests,
   pitfalls (~1.5 page)
5. Evaluation pipeline — two-phase Docker, sanitised workspace, rubric
   runner, knobs (`--no-web`, `--with-skill`, `--with-docs`) (~2 pages)
6. What we don't measure (threats to validity) (~0.5 page)

Total ~6.5 pages, which is right for a methodology chapter.

### 3. Why a custom pipeline, not SWE-bench / SkillsBench? (Recommendation: open with this)

The background chapter already lists the existing benchmarks and
their limitations. This chapter should open by collecting those into
**four concrete requirements** that none of the existing benchmarks
hit simultaneously:

1. **Framework-specific, runnable code.** SkillsBench grades many tasks
   by inspecting final text output. SWE-Skills-Bench's auto-generated
   tests mostly grep for expected file contents. We need tests that
   *exercise* the generated code through the framework's own runtime.
2. **Skill-aware A/B.** SWE-bench has no notion of skills at all. To
   measure whether a skill helps, the harness must support paired runs
   with/without a skill on the same task, with no other variables
   changing.
3. **Deterministic grading without paying an LLM bill per check.**
   This is the strongest single argument. SkillsBench uses LLM-as-judge
   for many checks; we use Koog's `getMockExecutor` so each task can be
   re-graded thousands of times for free. (Spring AI / LangGraph tasks
   use analogous mocking — see §3.3 of the chapter.)
4. **Honest no-skills baseline.** None of the existing benchmarks block
   the agent from `git clone`-ing the framework's source as a backdoor
   skill. We do, via `/etc/hosts` blackhole of github / maven mirrors,
   without blocking the model API.

Frame #4 prominently: it's a methodological contribution, not just
infrastructure. If readers walk away with one technical detail, it
should be "they thought about how a model-only run can secretly hit
GitHub and they fixed it."

---

## Draft section outline

### 5.1 Why a custom evaluation pipeline (~1 page)

Lead with the four requirements above. Map each to the specific gap in
related work that the background chapter introduced (HumanEval too
small; SWE-bench skill-agnostic; SkillsBench text-output grading;
SWE-Skills-Bench shallow generated tests). Close with: "we therefore
build *AgentSkillsBench*, an evaluation harness for framework-specific
coding tasks that is sandboxed, skill-aware, deterministic at grading
time, and protected against framework-source leakage."

This section is short on purpose: it earns the right to spend the next
five pages on mechanics.

### 5.2 Design goals (~0.5 page)

Bullet list with one short paragraph each:

- **Sandbox isolation.** Two-phase Docker: agent sees a sanitised
  workspace (only its task, no tests/solution), grader sees the full
  repo. Agent and grader run in separate containers; the agent's mount
  is read-write but excludes `tests/`, `solution/`, sibling tasks, and
  prior build artifacts.
- **No grading leakage.** Workspace is rebuilt per run from a
  deny-list ignore filter; tests and solution are never visible during
  the agent phase. `settings.gradle.kts` is regenerated to include
  only the current task so Gradle does not configure neighbouring
  task projects.
- **Deterministic scoring.** Tests use mocked LLM executors (Koog's
  `getMockExecutor`, mock `ChatModel` for Spring AI, stubbed nodes
  for LangGraph). No LLM API call during grading. Grading variance
  across runs ≈ 0; all variance is in the candidate's generation.
- **Partial credit.** Rubric file (`rubric.yaml`) decomposes each task
  into weighted checks: compile, structural greps, behavioural
  assertions. Failing one check costs only its points.
- **Skill-aware A/B.** Same task, same agent, with and without a
  `--with-skill` flag. Skills can be surfaced via three independent
  channels (workspace copy, native auto-discovery mount, prompt
  hint), each of which can be disabled — so we can measure whether
  improvement is from the skill content or just the prompt hint.
- **Honest no-skills baseline.** `--no-web` blackholes github / gitlab
  / bitbucket / repo1.maven.org / jitpack in the agent container's
  `/etc/hosts`, without blocking `api.anthropic.com` /
  `api.openai.com`. A no-skill run cannot bypass the missing-skill
  setup by `git clone`-ing the framework.

### 5.3 Task structure (~1 page)

Every task is a directory with the same six entries, regardless of
framework:

```
tasks/<id>/
├── instruction.md     # the only file shown to the agent
├── rubric.yaml        # weighted check list
├── tests/             # hidden test suite (graded)
├── solution/          # golden reference (sanity-checks the harness)
├── submission/        # agent writes here
└── build config       # build.gradle.kts | pom.xml | requirements.txt
```

Three points to make:

1. **Required entry point.** Every task pins an exact function
   signature in `instruction.md` (e.g. `fun buildAgent(executor:
   PromptExecutor): AIAgent<String, String>`). This is what lets the
   harness inject a mock executor without prescribing how the
   candidate builds the agent internally.
2. **Rubric is a small DSL.** Three check kinds: `compile-or-build`
   (gradle/maven/pytest invocation that must succeed), `structural`
   (ripgrep pattern in the submission directory), and behavioural
   (build-tool invocation of a specific test method). Listing 1 in
   the chapter shows a real rubric (e.g.
   `01-payment-status/rubric.yaml`).
3. **Per-framework adapter, not per-framework code.** Once we unify
   (see §1 of this plan), the only per-framework things are: image,
   build command, mock-executor strategy, blocklist host set, file
   extensions. Table 1 in the chapter shows the adapter parameters
   side-by-side for Koog / Spring AI / LangGraph.

### 5.4 Dataset construction (~1.5 page)

This is the section that doesn't exist yet and needs the most
thought. Possible structure:

- **What "a good task" means for us.** Each task must: (a) require the
  framework's API specifically, (b) admit at least two valid
  implementations (otherwise the grader is just an AST diff), (c) be
  scoreable with a mocked LLM, (d) fit in <300 LoC submission, (e)
  isolate one or two framework concerns (tool calling vs persistence
  vs RAG, etc.).
- **Coverage matrix.** Table listing every Koog task by tag:
  `single-tool`, `parallel-tools`, `routing`, `structured-output`,
  `mcp`, `rag`, `persistence`, `observability`, `chat-memory`. We
  should explain how we picked the tags (looking at the Koog
  feature surface) before listing them.
- **Authoring process per task.** This is honest detail that
  reviewers will want:
  1. Pick a Koog feature combination.
  2. Write the golden `solution/` first.
  3. Write `tests/` against the golden, run them, confirm pass.
  4. Define the agent contract (`buildAgent(executor: …)`) and refine
     the golden until the harness can inject a mock cleanly.
  5. Write `instruction.md` so the contract is unambiguous without
     leaking the solution structure.
  6. Score the golden — must be 100%. If it's not, the rubric or the
     tests are wrong.
  7. Run the no-skill baseline (claude-code, no `--with-skill`).
     If the baseline gets ≥80% the task is too easy; if it gets 0% on
     the compile check the instruction is unclear. Iterate until the
     no-skill baseline lands in a useful range.
- **Cross-framework task transfer.** When we wrote LangGraph and Spring
  AI tasks, we deliberately picked workflows that have a Koog
  analogue (basic chatbot, add tools, add memory, …) so cross-
  framework comparisons are meaningful. Worth a paragraph.
- **What we excluded and why.** Tasks rejected during authoring:
  anything requiring a real LLM call we couldn't mock, anything
  whose grader was an LLM-as-judge, anything that turned into a
  pure prompt-engineering exercise.

### 5.5 Evaluation pipeline (~2 pages)

This is where the technical content lives. Subsections:

- **Two-phase Docker.** Diagram: agent container (sanitised mount, has
  API key, has skill mount, blocked egress) → submission folder is
  rsynced to real repo → grader container (full repo mount, no API
  key, no skill mount, unblocked egress to maven for cache warmup).
- **Sandboxed agent workspace.** Built per run by `build_agent_workspace`:
  generate a fresh `settings.gradle.kts` that includes only the current
  task + harness, copy `buildSrc/` and `harness/` while filtering out
  `build/`, `.gradle/`, `.kotlin/`, `.idea/`, copy *only* the chosen
  instruction file (renamed to `instruction.md`), and create an empty
  `submission/src/main/kotlin/`. The agent never sees `tests/` or
  `solution/` for any task.
- **Skill injection (three channels).** (1) Workspace copy under
  `.skill/<name>/`. (2) Native auto-discovery mount at
  `~/.claude/skills/<name>/` for Claude Code, `~/.agents/skills/<name>/`
  for codex. (3) Prompt hint appended to `instruction.md` at
  invocation time. `--no-skill-hint` disables (1) and (3) so we can
  measure whether the agent's CLI discovers the skill on its own.
- **Mocked-LLM grading.** Lift the explanation from
  `koog-bench/ADR.md`: behavioural tests use `getMockExecutor` to
  return canned tool calls and answers, and the candidate's
  `ToolRegistry` dispatches to the candidate's actual tools by name.
  Show the shadow-tool pattern from
  `tasks/01-payment-status/tests/.../PaymentStatusAgentTest.kt`.
  Mention the analogous pattern in Spring AI (mock ChatClient) and
  LangGraph (stubbed model node).
- **Rubric runner.** Walks `rubric.yaml`, dispatches each check by
  `kind`, captures full logs to `results/<agent>/<run-label>/<task>/`,
  emits `<task>.rubric.json` and appends one row to `grades.csv`.
- **Determinism knobs.** `--reasoning low|medium|high`,
  `--new-instruction`, `--run-label`, `--no-web`,
  `--web-allow-from-skill`. Each gets one sentence describing what
  variance it controls.
- **Failure-mode handling.** Build-sanity check before grading
  (`compileSubmissionTestKotlin`); if it fails, every later rubric
  failure is flagged as possibly setup-related. Timeouts produce
  `status=agent_failed`; missing submission produces `0/total`
  rather than crashing.

### 5.6 What we don't measure (~0.5 page)

Threats to validity, kept honest:

- **Prompt engineering skill of the model.** The mocked LLM means the
  agent's prompt to the model doesn't matter — we measure framework
  use, not prompt craft. Defensible because the background chapter
  already explains why this is what we want.
- **Real LLM latency / cost.** All numbers are framework-correctness
  signal, not production cost. Reported separately in the results
  chapter for context.
- **Long-horizon work.** Tasks are bounded (<300 LoC). Agent skills
  for multi-day projects are out of scope.
- **Skill-induced regressions.** We measure *gains* from skills
  carefully but the harness as built does not detect cases where a
  bad skill made the no-skill baseline worse. (We catch some of this
  in the results chapter's failure-mode analysis but not all.)

---

## Items still to decide before writing LaTeX

- [ ] Unify the three benches? (My take above: yes, before submission.)
- [ ] How heavily to lean on koog-bench in §5.5 examples. The other two
      benches are useful for showing the harness generalises, but if we
      use Koog code listings throughout the chapter we have to be honest
      that Spring AI / LangGraph have fewer tasks and shallower
      coverage. Better to call this out in 5.4 than to soft-pedal it.
- [ ] Whether to include the architecture diagram (two-phase Docker)
      as a TikZ figure or a screenshot. TikZ matches the style of
      `04-koog-project-generator.tex`'s figure but is more work.
- [ ] Whether the dataset-construction section gets a per-task table
      or just per-framework summary stats. A per-task table is honest
      but takes a page; per-framework stats are faster to read.