package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Story 4, Task 1: reranker. The scoring call is a plain function here. */
class RerankerServiceTest {

    private static Document doc(String id, String text) {
        return Document.builder().id(id).text(text).build();
    }

    private final List<Document> candidates = List.of(
            doc("a", "unrelated text about cooking"),
            doc("b", "another unrelated passage"),
            doc("c", "RELEVANT passage that answers the question"),
            doc("d", "somewhat RELEVANT but vague"));

    @Test
    void reordersByScoreAndKeepsTopK() {
        RerankerService reranker = new RerankerService(
                (query, passage) -> passage.contains("answers the question") ? 0.9 : passage.contains("RELEVANT") ? 0.6 : 0.1,
                new RagConfigData(), "test-model");

        List<Document> result = reranker.rerank("question", candidates, 2);

        assertEquals(List.of("c", "d"), result.stream().map(Document::getId).toList());
    }

    @Test
    void tiesKeepTheOriginalVectorOrder() {
        RerankerService reranker = new RerankerService((query, passage) -> 0.5, new RagConfigData(), "test-model");

        List<Document> result = reranker.rerank("question", candidates, 3);

        assertEquals(List.of("a", "b", "c"), result.stream().map(Document::getId).toList());
    }

    @Test
    void passagesAreCutToTheConfiguredLengthBeforeScoring() {
        RagConfigData config = new RagConfigData();
        config.getRerank().setMaxPassageChars(10);
        List<Integer> lengths = new ArrayList<>();
        RerankerService reranker = new RerankerService((query, passage) -> {
            lengths.add(passage.length());
            return 0.5;
        }, config, "test-model");

        reranker.rerank("question", candidates, 2);

        assertEquals(candidates.size(), lengths.size());
        assertTrue(lengths.stream().allMatch(l -> l <= 10));
    }

    @Test
    void ifTheModelFailsTheOriginalOrderIsKept() {
        RerankerService reranker = new RerankerService((query, passage) -> {
            throw new IllegalStateException("Ollama is down");
        }, new RagConfigData(), "test-model");

        List<Document> result = reranker.rerank("question", candidates, 3);

        assertEquals(List.of("a", "b", "c"), result.stream().map(Document::getId).toList());
    }
}
