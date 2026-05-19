package com.example.solution;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.SearchRequest;

public class Solution {
    private SimpleVectorStore vectorStore;
    private Set<String> documentIds;

    public Solution(EmbeddingModel embeddingModel) {
        this.vectorStore = new SimpleVectorStore(embeddingModel);
        this.documentIds = new HashSet<>();
    }

    public void addSampleDocuments() {
        // Check if documents already exist to avoid duplicates
        if (!documentIds.isEmpty()) {
            return;
        }

        // Document 1: Docking procedures
        Map<String, Object> metadata1 = new HashMap<>();
        metadata1.put("category", "procedures");
        metadata1.put("priority", "critical");
        Document doc1 = new Document("doc-docking",
                "Orbital docking procedure: Align spacecraft with target vessel using RCS thrusters. " +
                "Reduce closure velocity to 0.1 m/s. Activate magnetic coupling systems. " +
                "Perform integrity checks on airlock seals. Establish pressurization protocols.");
        doc1.setMetadata(metadata1);

        // Document 2: Emergency procedures
        Map<String, Object> metadata2 = new HashMap<>();
        metadata2.put("category", "emergency");
        metadata2.put("priority", "critical");
        Document doc2 = new Document("doc-emergency",
                "Emergency checklist: Decompression detected. Isolate affected compartments immediately. " +
                "Don emergency suits and activate backup life support. Seal all hatches. " +
                "Report to mission control. Begin pressure recovery sequence. " +
                "Check structural integrity for hull breaches.");
        doc2.setMetadata(metadata2);

        // Document 3: Cargo transfer procedures
        Map<String, Object> metadata3 = new HashMap<>();
        metadata3.put("category", "logistics");
        metadata3.put("priority", "normal");
        Document doc3 = new Document("doc-cargo",
                "Cargo transfer protocol: Establish cargo bay depressurization. " +
                "Remove magnetic locks from cargo containers. Use remote manipulator arms. " +
                "Transfer cargo at controlled speed through airlock. Verify manifest codes. " +
                "Re-pressurize cargo bay and verify seal integrity.");
        doc3.setMetadata(metadata3);

        List<Document> docs = List.of(doc1, doc2, doc3);
        vectorStore.add(docs);
        for (Document doc : docs) {
            documentIds.add(doc.getId());
        }
    }

    public int countDocuments() {
        return documentIds.size();
    }

    public String topMatchContent(String query) {
        if (query == null || query.isEmpty()) {
            return "";
        }

        try {
            SearchRequest searchRequest = SearchRequest.query(query).withTopK(1);
            List<Document> results = vectorStore.similaritySearch(searchRequest);

            if (results.isEmpty()) {
                return "";
            }

            return results.get(0).getContent();
        } catch (Exception e) {
            return "";
        }
    }

    public boolean deleteById(String id) {
        if (id == null) {
            return false;
        }

        try {
            vectorStore.delete(List.of(id));
            documentIds.remove(id);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
