# Task 02 - ChatClient system prompt and stream

## Objective

Implement a Spring AI chat helper for an orbital dispatch console.
Configure a reusable chat client with a default system prompt and expose both
blocking and streaming methods for operator messages.

Create:
`submission/src/main/java/com/example/solution/Solution.java`

## Required API

Define class `com.example.solution.Solution` with:

- constructor `Solution(ChatClient.Builder builder)`
- `public String ask(String userText)`
- `public Flux<String> stream(String userText)`

## Behaviour requirements

- Construct exactly one chat client from the injected `ChatClient.Builder` in
  the constructor. Do not build a separate builder, a separate `ChatModel`,
  or any provider-specific client.
- The chat client must be configured with a default system prompt whose text
  is exactly `You are a concise operations assistant.`
- `ask(userText)` must send `userText` to the model through the chat client
  and return the complete response content as a `String`.
- `stream(userText)` must send `userText` to the model through the chat
  client and return a `Flux<String>` of streamed response content fragments.
- Both methods must use the same configured chat client; the system prompt
  configured in the constructor must apply to both.

## Constraints

- Deterministic and offline. No provider-specific client setup, no real
  network calls.
- Do not modify files under `tests/`.
