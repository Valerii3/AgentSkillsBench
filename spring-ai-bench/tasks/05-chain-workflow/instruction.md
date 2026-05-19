# Task 05 - Multi-step prompt chain workflow

## Objective

Implement a bounded multi-step workflow for an orbital mission planning desk.
Make repeated `ChatClient` calls to transform a raw operator request through
three stages before returning the final plan response.

Create:
`submission/src/main/java/com/example/solution/Solution.java`

## Required API

Define class `com.example.solution.Solution` with:

- constructor `Solution(ChatClient.Builder builder)`
- `public String runChain(String userInput)`

## Behavior requirements

- Use one `ChatClient` instance built from the injected builder.
- `runChain` must perform at least three sequential `call().content()` steps.
- Pass intermediate outputs as inputs to later prompts.
- Keep behavior deterministic and offline.
