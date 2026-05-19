# Java interop

Use this when the user is writing Java rather than Kotlin. The Koog DSL is Kotlin-first; Java has a fluent builder API with intentional differences. SKILL.md shows Kotlin patterns by default — translate them using the rules below.

## General translation rules

| Kotlin pattern | Java equivalent |
|---|---|
| `AIAgent(...)` constructor with named args | `AIAgent.builder().X(...).Y(...).build()` |
| Lambda-as-last-argument feature install | `.install(Feature.Feature, cfg -> { ... })` |
| `strategy<In, Out>("name") { ... }` | `AIAgentGraphStrategy.builder("name").withInput(...).withOutput(...)` + edges |
| `nodeLLMRequest()` (delegate) | `AIAgentNode.llmRequest()` (factory) |
| `nodeExecuteTool()` | `AIAgentNode.executeTool()` |
| `nodeLLMSendToolResult()` | `AIAgentNode.llmSendToolResult()` |
| `nodeLLMCompressHistory<T>()` | `AIAgentNode.llmCompressHistory("name").withInput(T.class).build()` |
| `onAssistantMessage { true }` | `.onIsInstance(Message.Assistant.class).transformed(Message.Assistant::getContent)` |
| `onToolCall { true }` | `.onIsInstance(Message.Tool.Call.class)` |
| `tool(::myFn)` | `.tool(MyClass.class.getMethod("myFn", String.class, ...))` |
| `tools(MyToolSet())` | `.tools(new MyToolSet())` |

## Basic agent (Java)

```java
AIAgent<String, String> agent = AIAgent.builder()
    .promptExecutor(simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")))
    .llmModel(OpenAIModels.Chat.GPT4o)
    .systemPrompt("You are a helpful assistant.")
    .temperature(0.7)
    .maxIterations(10)
    .build();

String result = agent.run("Hello!");
```

## Tools in Java

**Do not subclass Kotlin `Tool<Args, Result>` or `SimpleTool<Args>` from Java.** The `suspend execute(...)` method doesn't have a clean Java override. Use `@Tool` annotations on Java methods and register them by reflection:

```java
@LLMDescription(description = "Tools for getting weather information")
public class WeatherTools implements ToolSet {
    @Tool
    @LLMDescription(description = "Get the current weather for a location")
    public String getWeather(
        @LLMDescription(description = "The city and state/country") String location
    ) {
        return "The weather in " + location + " is sunny and 72°F";
    }
}

ToolRegistry toolRegistry = ToolRegistry.builder()
    .tools(new WeatherTools())
    .build();
```

Or for a free function-like static method:

```java
public final class CalculatorTool {
    @Tool(customName = "calculator")
    @LLMDescription(description = "A simple calculator that adds two digits (0-9).")
    public static int calculator(
        @LLMDescription(description = "First digit (0-9)") int digit1,
        @LLMDescription(description = "Second digit (0-9)") int digit2
    ) {
        if (digit1 < 0 || digit1 > 9) throw new IllegalArgumentException("digit1 out of range");
        if (digit2 < 0 || digit2 > 9) throw new IllegalArgumentException("digit2 out of range");
        return digit1 + digit2;
    }

    public static ToolRegistry registry() throws NoSuchMethodException {
        return ToolRegistry.builder()
            .tool(CalculatorTool.class.getMethod("calculator", int.class, int.class))
            .build();
    }
}
```

**Default parameters don't exist in Java.** Use method overloads:

```java
public String runDiagnostic(String deviceId) {           // convenience overload, not a @Tool
    return runDiagnostic(deviceId, "");
}

@Tool
@LLMDescription(description = "Run diagnostic on a device")
public String runDiagnostic(
    @LLMDescription(description = "Device ID") String deviceId,
    @LLMDescription(description = "Additional info (optional)") String additionalInfo
) { /* ... */ }
```

**Custom result objects need Kotlin `@Serializable` types.** If you need structured tool results, define the result class in Kotlin and reference it from Java; or return a `String` (e.g. Markdown) from the Java method.

## Graph strategy (Java)

```java
var graph = AIAgentGraphStrategy.builder("Simple calculator")
    .withInput(String.class)
    .withOutput(String.class);

var nodeSendInput      = AIAgentNode.llmRequest(true, "nodeSendInput");
var nodeExecuteTool    = AIAgentNode.executeTool("nodeExecuteTool");
var nodeSendToolResult = AIAgentNode.llmSendToolResult("nodeSendToolResult");

graph.edge(graph.nodeStart, nodeSendInput);
graph.edge(AIAgentEdge.builder()
    .from(nodeSendInput)
    .to(graph.nodeFinish)
    .onIsInstance(Message.Assistant.class)
    .transformed(Message.Assistant::getContent)
    .build());
graph.edge(AIAgentEdge.builder()
    .from(nodeSendInput)
    .to(nodeExecuteTool)
    .onIsInstance(Message.Tool.Call.class)
    .build());
graph.edge(nodeExecuteTool, nodeSendToolResult);
graph.edge(AIAgentEdge.builder()
    .from(nodeSendToolResult)
    .to(graph.nodeFinish)
    .onIsInstance(Message.Assistant.class)
    .transformed(Message.Assistant::getContent)
    .build());
graph.edge(AIAgentEdge.builder()
    .from(nodeSendToolResult)
    .to(nodeExecuteTool)
    .onIsInstance(Message.Tool.Call.class)
    .build());

AIAgent<String, String> agent = AIAgent.builder()
    .promptExecutor(promptExecutor)
    .llmModel(OllamaModels.Meta.LLAMA_3_2)
    .graphStrategy(graph.build())
    .toolRegistry(toolRegistry)
    .build();
```

## Predefined strategies (Java)

```java
AIAgent<String, String> chatAgent = AIAgent.builder()
    .promptExecutor(PromptExecutor.builder().openAI("OPENAI_API_KEY").build())
    .llmModel(OpenAIModels.Chat.O4Mini)
    .graphStrategy(AIAgentStrategies.chatAgentStrategy())
    .toolRegistry(toolRegistry)
    .build();

AIAgent<String, String> reActAgent = AIAgent.builder()
    .promptExecutor(PromptExecutor.builder().openAI("OPENAI_API_KEY").build())
    .llmModel(OpenAIModels.Chat.O4Mini)
    .graphStrategy(AIAgentStrategies.reActStrategy(1, "banking_agent"))
    .toolRegistry(toolRegistry)
    .build();
```

## EventHandler (Java)

```java
AIAgent<String, String> agent = AIAgent.builder()
    .promptExecutor(simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")))
    .llmModel(OpenAIModels.Chat.GPT4o)
    .install(EventHandler.Feature, config -> {
        config.onToolCallStarting(ctx -> {
            System.out.println("Tool called: " + ctx.getToolName()
                + " with args " + ctx.getToolArgs());
        });
    })
    .build();
```

## Persistence (Java)

```java
AIAgent<String, String> agent = AIAgent.<String, String>builder()
    .promptExecutor(simpleOllamaAIExecutor("http://localhost:11434"))
    .llmModel(OllamaModels.Meta.LLAMA_3_2)
    .install(Persistence.Feature, cfg -> {
        cfg.setStorage(new InMemoryPersistenceStorageProvider());
    })
    .build();
```

## Streaming (Java uses Reactive Streams)

`Flow.Publisher<StreamFrame>` instead of `Flow<StreamFrame>`. Subscribe with `Flow.Subscriber`:

```java
Flow.Publisher<StreamFrame> stream = session.requestLLMStreaming();
stream.subscribe(new Flow.Subscriber<>() {
    @Override public void onSubscribe(Flow.Subscription s) { s.request(Long.MAX_VALUE); }
    @Override public void onNext(StreamFrame frame) {
        if (frame instanceof StreamFrame.TextDelta delta) System.out.print(delta.getText());
        else if (frame instanceof StreamFrame.ToolCallComplete tc)
            System.out.println("Tool call: " + tc.getName() + " args=" + tc.getContent());
    }
    @Override public void onError(Throwable t) { t.printStackTrace(); }
    @Override public void onComplete() { }
});
```

`getText()`, `getSummary()`, `getIndex()`, `getId()`, `getName()`, `getContent()`, `getContentJson()`, `getContentJsonResult()`, `getFinishReason()`, `getMetaInfo()` are the Java getters for the streaming frame fields.

## Things that don't work or are awkward in Java

- Subclassing Kotlin `Tool` / `SimpleTool`.
- Default parameter values.
- Top-level functions as method references (use static methods on a class).
- The text-building Kotlin DSL (`markdown { }`, `xml { }`, `padding { }`) — pass plain strings instead.
- `MarkdownStructureDefinition` and `markdownStreamingParser` — not yet supported in Java per the docs.
- Custom `HistoryCompressionStrategy` — Kotlin only.

## Source

https://docs.koog.ai/ — every page has Kotlin/Java tabs. When in doubt, switch to the Java tab there before writing code.
