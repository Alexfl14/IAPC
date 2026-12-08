package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The pipeline: null filter = standard flow, wide top-N then rerank to top-k, fallback on reranker failure. */
class RetrievalServiceTest {

    VectorStore vectorStore;
    RagConfigData config;
    List<Document> twenty;

    @BeforeEach
    void setUp() {
        vectorStore = mock(VectorStore.class);
        config = new RagConfigData();
        twenty = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            twenty.add(Document.builder().id("d" + i).text("passage " + i).build());
        }
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(twenty);
    }

    private RetrievalService serviceWith(java.util.function.BiFunction<String, String, Double> scorer) {
        return new RetrievalService(vectorStore, new RerankerService(scorer, config, "test-model"), config);
    }

    @Test
    void nullFilterFallsThroughToTheStandardSearch() {
        serviceWith((q, p) -> 0.5).retrieve("q", 5, 0.3, null, false);

        ArgumentCaptor<SearchRequest> request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(request.capture());
        assertNull(request.getValue().getFilterExpression(), "no filter must be sent to the vector store");
    }

    @Test
    void validatedFilterIsPassedToTheVectorStore() {
        Filter.Expression filter = SearchFilter.toExpression(SearchFilter.parse(List.of("doc_id:eq:alpha"), null));

        serviceWith((q, p) -> 0.5).retrieve("q", 5, 0.3, filter, false);

        ArgumentCaptor<SearchRequest> request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(request.capture());
        assertNotNull(request.getValue().getFilterExpression());
    }

    @Test
    void retrievesWideTopNAndRerankedDownToTopK() {
        // The model rates the LAST candidate highest, so reranking must pull it to the front.
        RetrievalService service = serviceWith((q, p) -> p.contains("passage 19") ? 1.0 : 0.1);

        List<Document> result = service.retrieve("q", 5, 0.3, null, true);

        ArgumentCaptor<SearchRequest> request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore, atLeastOnce()).similaritySearch(request.capture());
        assertEquals(20, request.getValue().getTopK(), "a wider top-N must be retrieved");
        assertEquals(5, result.size());
        assertEquals("d19", result.get(0).getId());
    }

    @Test
    void rerankerFailureKeepsTheVectorOrder() {
        RetrievalService service = serviceWith((q, p) -> {
            throw new IllegalStateException("model unavailable");
        });

        List<Document> result = service.retrieve("q", 5, 0.3, null, true);

        assertEquals(List.of("d0", "d1", "d2", "d3", "d4"), result.stream().map(Document::getId).toList());
    }

    @Test
    void rerankCanBeSwitchedOff() {
        config.getRerank().setEnabled(false);
        RetrievalService service = serviceWith((q, p) -> 1.0);

        List<Document> result = service.retrieve("q", 5, 0.3, null, true);

        ArgumentCaptor<SearchRequest> request = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(request.capture());
        assertEquals(5, request.getValue().getTopK(), "no reranking means no wider search");
        assertEquals(twenty, result, "results come back in plain vector order");
    }
}
