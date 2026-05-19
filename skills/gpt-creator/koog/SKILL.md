---
name: koog
description: Build, modify, debug, review, or test Kotlin/Java projects that use JetBrains Koog, the Kotlin AI agent framework. Use when working with Koog agents, AIAgent, prompts, prompt executors, LLM clients, strategies, graph-based agents, nodes, subgraphs, tools, Tool/Args/Result/execute, ToolRegistry, features, structured output, streaming, history compression, persistence, testing, ai.koog.* imports, or Gradle/Maven projects with Koog dependencies such as ai.koog:koog-agents or agents-test.
---

# Koog

## Ground Rules

Use this skill for Koog-based Kotlin and Java agent code. Treat the Koog documentation as the source of truth:

- Main docs: https://docs.koog.ai/
- API reference: https://api.koog.ai/

Do not invent Koog APIs, import paths, model constants, or constructor signatures. If an exact type, package, argument, or feature name is unclear, check the current docs/API reference and inspect existing project code before editing.

## First Pass

1. Identify the project shape: Gradle Kotlin/Groovy or Maven, Kotlin/JVM or multiplatform, Java interop, tests, and existing Koog version.
2. Search for `ai.koog`, `AIAgent`, `ToolRegistry`, `strategy<`, `nodeLLM`, `PromptExecutor`, and Koog dependencies.
3. Preserve the project's current Koog version and style unless the user asks to upgrade.
4. Prefer deterministic tests with Koog testing utilities over real LLM calls.
5. Keep API keys in environment variables. Never hardcode provider keys.

Current docs examples use JDK 17+, Kotlin 2.2.0+, Gradle 8.0+ or Maven 3.8+, and `ai.koog:koog-agents:0.7.1`. Verify current docs before adding or upgrading dependencies.

## Docs Map

Open the relevant docs before writing code that depends on exact signatures:

- Setup/basic agents: https://docs.koog.ai/quickstart/ and https://docs.koog.ai/agents/basic-agents/
- Graph agents: https://docs.koog.ai/agents/graph-based-agents/
- Prompts: https://docs.koog.ai/prompts/prompt-creation/
- LLM clients: https://docs.koog.ai/prompts/llm-clients/
- Prompt executors: https://docs.koog.ai/prompts/prompt-executors/
- Strategy nodes/components: https://docs.koog.ai/nodes-and-components/
- Predefined strategies: https://docs.koog.ai/predefined-agent-strategies/
- Custom strategy graphs: https://docs.koog.ai/custom-strategy-graphs/
- Parallel nodes: https://docs.koog.ai/parallel-node-execution/
- Data between nodes: https://docs.koog.ai/data-transfer-between-nodes/
- Tools overview: https://docs.koog.ai/tools-overview/
- Annotation tools: https://docs.koog.ai/annotation-based-tools/
- Class-based tools: https://docs.koog.ai/class-based-tools/
- Structured output: https://docs.koog.ai/structured-output/
- Streaming: https://docs.koog.ai/streaming-api/
- History compression: https://docs.koog.ai/history-compression/
- Persistence: https://docs.koog.ai/features/agent-persistence/
- Testing: https://docs.koog.ai/testing/

## Dependency Guidance

For Gradle Kotlin projects, add Koog only when absent and needed:

```kotlin
dependencies {
    implementation("ai.koog:koog-agents:<version>")
}
```

For tests, add the Koog test artifact matching the project's Koog version when available:

```kotlin
dependencies {
    testImplementation("ai.koog:agents-test:<version>")
    testImplementation(kotlin("test"))
}
```

Use the project wrapper when present: `./gradlew test`, `./gradlew build`, or the narrowest relevant task. If a repo uses version catalogs or convention plugins, update those instead of adding inline dependency strings.

## Agent Construction

Use `AIAgent` for normal agents. A basic agent needs a prompt executor and an LLM model; optional pieces include `systemPrompt`, `temperature`, `toolRegistry`, `strategy`, `agentConfig`, `maxIterations`, and installed features. Confirm exact parameters against docs or existing code.

Prefer this order of complexity:

1. Basic `AIAgent` for simple chat/tool workflows.
2. Predefined strategies such as `chatAgentStrategy()` or ReAct when the workflow matches.
3. Custom `strategy<Input, Output>("name")` only when the behavior needs explicit graph control.

Set `maxIterations` deliberately for tool-using agents to avoid runaway loops. The docs describe a default of 50 and show lowering it for simple agents.

## Prompts And Executors

Use Koog prompt DSLs instead of hand-built provider payloads:

```kotlin
val prompt = prompt("unique_prompt_id") {
    system("Role, constraints, and behavior.")
    user("The user request.")
    assistant("Optional few-shot response.")
}
```

Use `LLMParams` for model behavior such as `temperature`, `maxTokens`, `numberOfChoices`, `toolChoice`, and `schema`. Extend prompts with `prompt(existingPrompt) { ... }` when continuing a known prompt.

Choose execution primitives carefully:

- Use an `LLMClient` for direct single-provider prompt calls.
- Use a `PromptExecutor` for agents, multiple providers, fallbacks, lifecycle management, or production routing.
- Use predefined executors such as `simpleOpenAIExecutor`, `simpleAnthropicExecutor`, `simpleGoogleAIExecutor`, and `simpleOllamaAIExecutor` only after confirming current docs/imports.
- Use `MultiLLMPromptExecutor` when switching across providers.
- Treat `RoutingLLMPromptExecutor` as experimental if the docs require opt-in.

## Strategies And Graphs

Model custom agents as typed strategy graphs. Every graph must connect `nodeStart` to `nodeFinish`; edge conditions choose paths, and edge transforms adapt one node's output type to the next node's input type.

Common nodes from the docs include:

- `nodeLLMRequest` for LLM responses with optional tool calls.
- `nodeExecuteTool` for one tool call.
- `nodeLLMSendToolResult` for sending one tool result back to the LLM.
- `nodeExecuteMultipleTools` and `nodeLLMSendMultipleToolResults` for multi-tool workflows.
- `nodeLLMRequestStructured` for structured output.
- `nodeLLMRequestStreaming` for streaming output.
- `nodeLLMCompressHistory` for long conversations.
- `nodeAppendPrompt` for modifying context before a request.

Use `onAssistantMessage`, `onToolCall`, `onCondition`, or `onIsInstance(... ) transformed { ... }` as appropriate, but verify signatures before coding. For shared state between nodes or subgraphs, use typed `AIAgentStorageKey<T>` via `createStorageKey`, not untyped maps or globals.

Keep graphs simple. Add parallel node execution only for independent work and define an explicit merge strategy such as `selectBy`, `selectByMax`, `selectByIndex`, or `fold`.

## Tools

Follow Koog's tool workflow:

1. Implement or reuse a tool.
2. Register it in a `ToolRegistry`.
3. Pass the registry to the agent.
4. Let the agent/session execute tools through Koog context APIs.

For JVM-only Kotlin/Java tools that expose existing functions, use annotation-based tools:

- Put tools in a class implementing `ToolSet`.
- Mark callable functions with `@Tool`.
- Add `@LLMDescription` to the class, every tool, and every parameter.
- Use primitive/simple parameter types when possible.

For Kotlin multiplatform or richer behavior, use class-based tools:

- Use `Tool<Args, Result>` when returning structured/non-text results or needing full control.
- Use `SimpleTool<Args>` for text results.
- Make `Args` serializable and annotate fields with `@property:LLMDescription`.
- Implement `execute(args)` and validate arguments inside `Args` or execution.

Java should use annotation-based methods with reflection registration. Do not subclass Kotlin `Tool` or `SimpleTool` from Java unless current docs explicitly support it.

Tool best practices:

- Keep each tool focused and deterministic.
- Return informative results that the LLM can use.
- Handle errors gracefully and return actionable failure text where appropriate.
- Group related tools into one `ToolSet`.
- Provide system-prompt guidance when the agent must choose tools in a specific sequence.

## Structured Output

Use structured output when downstream code needs predictable data. Define Kotlin data classes with:

- `@Serializable`
- `@SerialName`
- `@LLMDescription` on the class
- `@property:LLMDescription` on fields

Use the simplest layer that fits:

- Prompt executor layer: `executeStructured<T>(...)` for standalone requests.
- Agent LLM context: `llm.writeSession { requestLLMStructured<T>(...) }`.
- Node layer: `nodeLLMRequestStructured<T>(...)` inside strategy graphs.

Handle `Result<StructuredResponse<T>>` explicitly. Provide examples when possible, use `StructureFixingParser` for malformed output recovery when warranted, and start with simple structures before nested collections, maps, enums, or sealed polymorphism.

## Streaming

Use streaming for real-time UI, incremental parsing, reasoning/tool-call frame handling, or tool triggering while output arrives.

Koog streaming works with frames such as delta frames (`TextDelta`, `ReasoningDelta`, `ToolCallDelta`), complete frames (`TextComplete`, `ReasoningComplete`, `ToolCallComplete`), and `End`. Use delta frames for live display and complete frames for final processing. In agent strategies, verify `requestLLMStreaming` or `nodeLLMRequestStreaming` signatures before coding.

## History, Memory, And Persistence

Use history compression for long-running conversations or between logical strategy steps. Prefer the built-in `nodeLLMCompressHistory` node in graphs, and choose the compression strategy based on need:

- Whole history for broad summarization.
- Last N messages when recent context matters.
- Chunked compression for very large histories.
- Fact retrieval when the agent needs durable facts.

Preserve memory when compression should not discard stored facts or operational state.

Use persistence when the agent must resume, roll back, or survive process boundaries. Install the `Persistence` feature and choose a storage provider intentionally:

- `NoPersistenceStorageProvider` is the documented default no-op.
- `InMemoryPersistenceStorageProvider` is useful for tests and transient runs.
- `FilePersistenceStorageProvider` is appropriate when checkpoints must survive restarts.

Be careful with tool side effects. Persistence captures agent state, but external side effects may need explicit rollback or idempotency.

## Features And Observability

Install Koog features through the agent configuration block or Java builder only after checking current docs. Common feature areas include event handlers, tracing, chat memory, agent memory, long-term memory, OpenTelemetry, custom features, and persistence.

Use `handleEvents` or `EventHandler.Feature` for debugging hooks such as tool-call logging. Prefer tracing/OpenTelemetry integrations when diagnosing production behavior, and keep test output deterministic.

## Testing

Prefer Koog's testing utilities and mock executors over real model calls:

- Use `getMockExecutor { ... }` or the Java `MockExecutor` builder to mock LLM responses.
- Mock tool calls and tool results for tool workflows.
- Test graph structure, node behavior, edge connections, and conditional routing.
- Add real-provider tests only as opt-in integration tests guarded by environment variables.

When fixing a bug, add the narrowest deterministic test that would have failed before the change. For graph changes, cover both the successful route and the important fallback/error route.

## Review Checklist

Before finishing Koog work:

- Confirm exact Koog symbols against project code or docs when they were newly introduced.
- Verify Gradle/Maven dependencies and versions are consistent.
- Ensure API keys come from environment/configuration.
- Ensure tools are registered and described well enough for the LLM to select them.
- Ensure graph edges cover every intended path from start to finish.
- Ensure structured-output failures are handled.
- Run the relevant Gradle/Maven tests or explain why they could not run.
