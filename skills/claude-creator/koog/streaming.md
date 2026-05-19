# Streaming API (deep dive)

Use this when the user needs more than just "text chunks arriving" — e.g. real-time tool dispatch, reasoning frames, Markdown-structured streaming, or parallel tool calls from a stream.

`requestLLMStreaming()` returns `Flow<StreamFrame>` (Kotlin) / `Flow.Publisher<StreamFrame>` (Java).

## Frame taxonomy

**Delta frames** (incremental, ideal for live UI):

- `StreamFrame.TextDelta(text: String, index: Int?)`
- `StreamFrame.ReasoningDelta(text: String?, summary: String?, index: Int?)`
- `StreamFrame.ToolCallDelta(id: String?, name: String?, content: String?, index: Int?)`

**Complete frames** (full content, ideal for final processing):

- `StreamFrame.TextComplete(text: String, index: Int?)`
- `StreamFrame.ReasoningComplete(text: List<String>, summary: List<String>?, encrypted: String?, index: Int?)`
- `StreamFrame.ToolCallComplete(id: String?, name: String, content: String, index: Int?)` — also exposes `contentJson` and `contentJsonResult` for safe JSON parsing.

**End marker**:

- `StreamFrame.End(finishReason: String?, metaInfo: ResponseMetaInfo)`

## Reading frames

```kotlin
llm.writeSession {
    appendPrompt { user("Tell me a joke, then call a tool with JSON args.") }
    val stream = requestLLMStreaming()
    stream.collect { frame ->
        when (frame) {
            is StreamFrame.TextDelta        -> print(frame.text)
            is StreamFrame.ReasoningDelta   -> print("[Reasoning] ${frame.text}")
            is StreamFrame.ToolCallComplete -> println("\n🔧 ${frame.name}(${frame.content})")
            is StreamFrame.End              -> println("\n[END] ${frame.finishReason}")
            else -> {} // TextComplete, ToolCallDelta, ReasoningComplete
        }
    }
}
```

## Reasoning frames

Models such as Claude Sonnet 4.5 and GPT-o1 emit `ReasoningDelta` / `ReasoningComplete` during the thinking phase. Show them as they arrive for transparency or store them as a summary:

```kotlin
val reasoningSteps = mutableListOf<String>()
stream.collect { frame ->
    when (frame) {
        is StreamFrame.ReasoningDelta -> {
            frame.text?.let { reasoningSteps += it; print(it) }
            frame.summary?.let { print(it) }
        }
        is StreamFrame.ReasoningComplete ->
            println("Complete reasoning: ${frame.text.joinToString("")}")
        is StreamFrame.TextDelta -> print(frame.text)
        else -> {}
    }
}
```

## Deriving plain text

If you have parsers expecting `Flow<String>`:

- `frames.filterTextOnly()` — strips to a `Flow<String>` of text chunks.
- `frames.collectText()` — gathers all text into one `String` after End.

## Converting frames to `Message.Response`

After collecting frames into a `List<StreamFrame>`:

- `toAssistantMessageOrNull()` → `Message.Assistant?`
- `toReasoningMessageOrNull()` → `Message.Reasoning?`
- `toToolCallMessages()` → `List<Message.Tool.Call>`
- `toMessageResponses()` → all complete frames as their `Message.Response` equivalents.

## Streaming events via the EventHandler feature

You can also subscribe at the agent level instead of inside a session:

```kotlin
handleEvents {
    onLLMStreamingFrameReceived { ctx ->
        when (val frame = ctx.streamFrame) {
            is StreamFrame.TextDelta      -> print(frame.text)
            is StreamFrame.ReasoningDelta -> print("[Reasoning] ${frame.text}")
            else -> {}
        }
    }
    onLLMStreamingFailed    { ctx -> println("❌ ${ctx.error}") }
    onLLMStreamingCompleted { println("🏁 Done") }
}
```

## Structured streaming (Markdown example)

When the output should be parsed as it arrives (e.g. a stream of book entries), define a `MarkdownStructureDefinition` and use `markdownStreamingParser`:

```kotlin
fun markdownBookDefinition() = MarkdownStructureDefinition("bookList",
    schema = {
        markdown {
            header(1, "title")
            bulleted { item("author"); item("description") }
        }
    },
    examples = {
        markdown {
            header(1, "The Great Gatsby")
            bulleted {
                item("F. Scott Fitzgerald")
                item("A novel set in the Jazz Age...")
            }
        }
    }
)

fun parseMarkdownStreamToBooks(stream: Flow<StreamFrame>): Flow<Book> = flow {
    markdownStreamingParser {
        var title = ""
        val bullets = mutableListOf<String>()

        onHeader(1) { headerText ->
            if (title.isNotEmpty() && bullets.isNotEmpty()) {
                emit(Book(title, bullets.getOrNull(0) ?: "", bullets.getOrNull(1) ?: ""))
            }
            title = headerText
            bullets.clear()
        }
        onBullet { bullets += it }
        onFinishStream {
            if (title.isNotEmpty() && bullets.isNotEmpty()) {
                emit(Book(title, bullets.getOrNull(0) ?: "", bullets.getOrNull(1) ?: ""))
            }
        }
    }.parseStream(stream.filterTextOnly())
}
```

Parser handlers: `onHeader(level) { }`, `onBullet { }`, `onCodeBlock { }`, `onLineMatching(Regex) { }`, `onFinishStream { remainingText -> }`.

## Streaming + tools

Dispatch tool calls as items are parsed. Three options, in order of preference:

```kotlin
llm.writeSession {
    appendPrompt { user(input) }
    val markdownStream = requestLLMStreaming(mdDefinition)

    parseMarkdownStreamToBooks(markdownStream).collect { book ->
        callToolRaw(BookTool.NAME, book)
        // or: callTool(BookTool::class, book)
        // or: callTool<BookTool>(book)
        // or: findTool(BookTool::class).execute(book)
    }

    // Parallel:
    parseMarkdownStreamToBooks(markdownStream)
        .toParallelToolCallsRaw(toolClass = BookTool::class)
        .collect { println("Tool result: $it") }
}
```

## Best practices

- Use delta frames for UI; complete frames for state.
- Always check for null/empty when parsing structured data — partial chunks happen.
- Use `onFinishStream` to flush remaining buffered data and free resources.
- For independent items, use parallel tool calls (`toParallelToolCallsRaw`) — much faster than serial.
- Wrap stream collection in try/catch or use the `onLLMStreamingFailed` event handler for error reporting.

Source: https://docs.koog.ai/streaming-api/
