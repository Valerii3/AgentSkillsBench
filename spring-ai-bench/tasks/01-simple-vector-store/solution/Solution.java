package com.example.solution;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import java.util.List;
import java.util.Map;

public class Solution {

    private final SimpleVectorStore store;

    public Solution(EmbeddingModel embeddingModel) {
        this.store = SimpleVectorStore.builder(embeddingModel).build();
    }

    public void addSampleDocuments() {
        var docs = List.of(
                new Document("Docking policy alpha", Map.of("section", "ops")),
                new Document("Emergency checklist beta", Map.of("section", "safety"))
        );
        store.add(docs);
    }

    public int countDocuments() {
        return store.similaritySearch(SearchRequest.builder().query("policy").topK(10).build()).size();
    }

    public String topMatchContent(String query) {
        var results = store.similaritySearch(SearchRequest.builder().query(query).topK(1).build());
        if (results.isEmpty()) {
            return "";
        }
        return results.get(0).getText();
    }

    public boolean deleteById(String id) {
        return store.delete(List.of(id)).isEmpty();
    }
}
