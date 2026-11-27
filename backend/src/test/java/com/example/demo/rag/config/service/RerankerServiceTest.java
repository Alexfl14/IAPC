package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Story 4, Task 1: reranker. The model call is a plain function here. */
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
                (system, user) -> user.contains("answers the question") ? "10" : user.contains("RELEVANT") ? "6" : "Score: 1",
                new RagConfigData(), "test-model");

        List<Document> result = reranker.rerank("question", candidates, 2);

        assertEquals(List.of("c", "d"), result.stream().map(Document::getId).toList());
    }

    @Test
    void tiesKeepTheOriginalVectorOrder() {
        RerankerService reranker = new RerankerService((system, user) -> "5", new RagConfigData(), "test-model");

        List<Document> result = reranker.rerank("question", candidates, 3);

        assertEquals(List.of("a", "b", "c"), result.stream().map(Document::getId).toList());
    }

    @Test
    void unreadableAnswerForOnePassageJustRanksItLast() {
        RerankerService reranker = new RerankerService(
                (system, user) -> user.contains("answers the question") ? "no idea" : "4", new RagConfigData(), "test-model");

        List<Document> result = reranker.rerank("question", candidates, 4);

        assertEquals("c", result.get(3).getId());
    }

    @Test
    void ifTheModelFailsTheOriginalOrderIsKept() {
        RerankerService reranker = new RerankerService((system, user) -> {
            throw new IllegalStateException("Ollama is down");
        }, new RagConfigData(), "test-model");

        List<Document> result = reranker.rerank("question", candidates, 3);

        assertEquals(List.of("a", "b", "c"), result.stream().map(Document::getId).toList());
    }
}
