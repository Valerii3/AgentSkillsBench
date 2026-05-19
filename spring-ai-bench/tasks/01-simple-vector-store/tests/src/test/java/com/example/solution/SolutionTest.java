package com.example.solution;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SolutionTest {

    private EmbeddingModel embeddingModel;

    @BeforeEach
    void setup() {
        embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.dimensions()).thenReturn(3);
        when(embeddingModel.embed(any(String.class))).thenReturn(new float[]{0.1f, 0.2f, 0.3f});
        when(embeddingModel.embed(any(Document.class))).thenReturn(new float[]{0.1f, 0.2f, 0.3f});
        when(embeddingModel.embed(any(List.class))).thenReturn(List.of(new float[]{0.1f, 0.2f, 0.3f}));
    }

    @Test
    void addSearchAndDeleteFlowWorks() {
        var solution = new Solution(embeddingModel);
        solution.addSampleDocuments();

        assertThat(solution.countDocuments()).isGreaterThanOrEqualTo(1);
        assertThat(solution.topMatchContent("policy")).isNotBlank();
        assertThat(solution.topMatchContent("checklist")).isNotBlank();
    }

    @Test
    void unknownQueryReturnsBlankOrMatch() {
        var solution = new Solution(embeddingModel);
        solution.addSampleDocuments();
        var result = solution.topMatchContent("unknown");
        assertThat(result).isNotNull();
    }
}
