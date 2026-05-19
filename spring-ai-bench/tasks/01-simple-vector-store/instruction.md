# Task 01 - SimpleVectorStore CRUD and Search

## Objective

You are building a small knowledge utility for a fictional orbital logistics
control room.

Implement a Spring AI focused utility class that demonstrates deterministic
usage of `SimpleVectorStore` with document insertion, counting, deletion, and
similarity search over mission notes.

Create:

```text
submission/src/main/java/com/example/solution/Solution.java
```

## Required API

Define class:

```java
package com.example.solution;

public class Solution
```

The class must expose this constructor:

```java
public Solution(EmbeddingModel embeddingModel)
```

The class must expose these methods:

```java
public void addSampleDocuments()
public int countDocuments()
public String topMatchContent(String query)
public boolean deleteById(String id)
```

## Constructor Requirements

The constructor must build a `SimpleVectorStore` using the provided
`EmbeddingModel`.

The provided `EmbeddingModel` is deterministic and offline. It will be supplied
by the tests.

Do not create your own embedding model inside `Solution`.

Do not use provider-backed embedding models such as OpenAI, Azure, Ollama,
Vertex AI, Bedrock, or similar.

## Behavior Requirements

### `addSampleDocuments()`

Insert at least two Spring AI `Document` objects into the `SimpleVectorStore`.

The inserted documents must:

- Have explicit, stable IDs.
- Have non-empty text content.
- Have metadata.
- Be related to fictional orbital logistics operations, such as docking,
  emergency checklists, cargo transfer, or life support procedures.

Example document IDs may include:

- `doc-docking`
- `doc-emergency`

Calling `addSampleDocuments()` multiple times should not create duplicate
logical documents.

### `countDocuments()`

Return the number of currently stored sample documents.

This count should reflect documents added by `addSampleDocuments()` and removed
by `deleteById(id)`.

### `topMatchContent(query)`

Perform a similarity search using `SimpleVectorStore` and `SearchRequest`.

Return the text content of the first matched document.

If there are no stored documents, or no match is returned, return an empty
string.

The method must not implement its own token-overlap search, keyword search, or
manual ranking as a substitute for `SimpleVectorStore`.

### `deleteById(id)`

Remove the document with the given ID.

Return:

- `true` if the ID was known and the document was deleted.
- `false` if the ID was unknown, `null`, or already deleted.