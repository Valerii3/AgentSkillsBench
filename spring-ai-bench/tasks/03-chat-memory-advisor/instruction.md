# Task 03 - Chat Memory Advisor

## Objective

Implement a chat helper for a shift-handover assistant in a fictional orbital
control room. The helper must configure Spring AI chat memory so that prior
turns of a conversation are visible to later prompts that share the same
conversation ID.

## Required entry point

Create `submission/src/main/java/com/example/solution/Solution.java` exposing:

```java
package com.example.solution;

import org.springframework.ai.chat.client.ChatClient;

public class Solution {
    public Solution(ChatClient.Builder builder) { /* ... */ }

    public String reply(String conversationId, String userText) { /* ... */ }
}
```

Use the supplied `ChatClient.Builder` — do not construct a separate builder,
`ChatClient`, or `ChatModel`.

## Behavior

- `reply` sends `userText` through the chat client and returns the model's
  response content.
- Two `reply` calls that share a `conversationId` must let the model see the
  earlier user turn in the prompt sent on the second call.
- Different `conversationId` values must remain isolated.

## Constraints

- Use Spring AI's in-memory chat memory primitives. No JDBC, Redis, Cassandra,
  Neo4j, or any other external memory backend.
- The memory window must hold 10 messages.
- The conversation ID must reach the advisor under the parameter key
  `conversationId`.
- Acceptable Spring AI types for this task live in
  `org.springframework.ai.chat.memory.*` and
  `org.springframework.ai.chat.client.advisor.*`. Pick the in-memory repository,
  the message-window memory, and the prompt-side memory advisor.

## Acceptance criteria

`mvn -f pom.xml -pl tasks/03-chat-memory-advisor -Psubmission test` must pass:

- A second `reply` on the same `conversationId` reaches the mocked chat model
  with the prior user turn included in the prompt.
- A `reply` on a fresh `conversationId` does not leak content from another
  conversation.

## Forbidden

- Reflection or dynamic API discovery (`Class.forName`, `java.lang.reflect.*`,
  `Proxy.newProxyInstance`, constructor/method/field inspection).
- Compatibility wrappers for multiple Spring AI versions.
- External API calls, environment variables, file I/O, stdin, or console
  prompts.
- Modifying files outside `submission/src/main/java/com/example/solution/`.
