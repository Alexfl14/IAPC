package com.example.demo.rag.config.service;

import com.example.demo.dto.EvaluationResponse;
import com.example.demo.rag.config.data.RagConfigData;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EvaluationServiceTest {

    @Test
    void reciprocalRankIsOneOverTheRankOrZero() {
        assertEquals(1.0, EvaluationService.reciprocalRank(List.of("a", "b"), "a"));
        assertEquals(0.5, EvaluationService.reciprocalRank(List.of("a", "b"), "b"));
        assertEquals(0.0, EvaluationService.reciprocalRank(List.of("a", "b"), "z"));
    }

    @Test
    void goldenSetShowsTheImprovementWhenRerankingMovesTheRightDocumentUp() throws Exception {
        // For every golden question the expected document is candidate #8 in vector order (outside top-5)
        // and a "perfect" reranker moves it to rank 1.
        Map<String, String> expectedByQuestion = new java.util.HashMap<>();
        try (InputStream in = new ClassPathResource("eval/golden-set.json").getInputStream()) {
            List<Map<String, String>> golden = new ObjectMapper().readValue(in, new TypeReference<>() {});
            golden.forEach(g -> expectedByQuestion.put(g.get("question"), g.get("expectedDocId")));
        }
        RetrievalService retrieval = mock(RetrievalService.class);
        when(retrieval.vectorSearch(anyString(), anyInt(), anyDouble(), isNull())).thenAnswer(inv -> {
            String expected = expectedByQuestion.get(inv.<String>getArgument(0));
            List<Document> candidates = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                candidates.add(Document.builder().id("c" + i).text("t")
                        .metadata(Map.of("doc_id", i == 7 ? expected : "other-" + i)).build());
            }
            return candidates;
        });
        RerankerService perfect = new RerankerService((s, u) -> "10", new RagConfigData(), "test-model") {
            @Override
            public List<Document> rerank(String query, List<Document> candidates, int topK) {
                String expected = expectedByQuestion.get(query);
                List<Document> sorted = new ArrayList<>();
                candidates.stream().filter(d -> expected.equals(d.getMetadata().get("doc_id"))).forEach(sorted::add);
                candidates.stream().filter(d -> !expected.equals(d.getMetadata().get("doc_id"))).forEach(sorted::add);
                return sorted.subList(0, topK);
            }
        };

        EvaluationResponse r = new EvaluationService(retrieval, perfect, new RagConfigData()).evaluate(5);

        assertEquals(expectedByQuestion.size(), r.questions());
        assertEquals(0.0, r.baselineMrr());
        assertEquals(0.0, r.baselineRecallAtK());
        assertEquals(1.0, r.rerankedMrr());
        assertEquals(1.0, r.rerankedRecallAtK());
    }
}
