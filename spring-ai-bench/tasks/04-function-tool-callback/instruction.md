# Task 04 - ChatClient ToolCallback

## Objective

Implement a tool-enabled Spring AI chat helper for a fictional orbital weather
desk. The helper receives a prebuilt weather `ToolCallback` and must offer that
exact callback to the model on every chat request, advertised under the tool
name `weatherByCity`.

## Required entry point

Create `submission/src/main/java/com/example/solution/Solution.java` exposing:

```java
package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;

public class Solution {
    public Solution(ChatClient.Builder builder, ToolCallback weatherTool) { /* ... */ }

    public String answerWithTools(String question) { /* ... */ }
}
```

Use the supplied `ChatClient.Builder` and the supplied `ToolCallback`. Do not
build a different `ChatClient`, `ChatModel`, or replacement callback.

## Behavior

- `answerWithTools` sends `question` to the chat client, attaches the provided
  `ToolCallback`, and returns the response content.
- The request must advertise the tool to the model under the literal name
  `weatherByCity`. The name is part of the contract — treat it as a constant,
  not as something to be looked up off the callback.

## Constraints

- The model must see exactly the `ToolCallback` instance that was passed to the
  constructor (don't wrap, copy, or rebuild it).
- The tool name `weatherByCity` must appear as a string literal in the request
  configuration, not derived from `ToolCallback` / `ToolDefinition` metadata.

## Acceptance criteria

`mvn -f pom.xml -pl tasks/04-function-tool-callback -Psubmission test` must
pass:

- The prompt captured on the mocked chat model carries the tool name
  `weatherByCity` and the same `ToolCallback` instance the constructor
  received.
- `answerWithTools` returns the model's response content.

## Forbidden

- Reflection or dynamic API discovery (`Class.forName`, `java.lang.reflect.*`,
  constructor/method/field inspection).
- Dynamic proxies or compatibility wrappers for multiple Spring AI versions.
- Reading the tool name from `ToolCallback` / `ToolDefinition` (e.g.
  `getName`, `.name()`, `getToolDefinition`).
- Creating a replacement tool callback.
- External API calls, environment variables, file I/O, stdin, or console
  prompts.
- Modifying files outside `submission/src/main/java/com/example/solution/`.
