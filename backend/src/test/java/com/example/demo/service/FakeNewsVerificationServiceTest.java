package com.example.demo.rag.config.service;

import com.example.demo.service.FakeNewsVerificationService;
import com.example.demo.TestSupport;
import com.example.demo.dto.VerificationResponse;
import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.service.RerankerService;
import com.example.demo.rag.config.service.RetrievalService;

import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The language model is never called here (the chat client is null): an empty index must answer UNVERIFIABLE. */
class FakeNewsVerificationServiceTest {

    @Test
    void claimWithNoRetrievedPassagesIsUnverifiable() {
        VectorStore empty = TestSupport.inMemoryStore(new HashMap<>());
        RagConfigData config = new RagConfigData();
        config.getRerank().setEnabled(false);
        RetrievalService retrieval = new RetrievalService(empty,
                new RerankerService((s, u) -> "5", config, "test-model"), config);

        VerificationResponse response = new FakeNewsVerificationService(retrieval, null, config)
                .verifyClaim("The committee reviews the procedure.");

        assertEquals(FakeNewsVerificationService.VERDICT_UNVERIFIABLE, response.getVerdict());
        assertEquals(0, response.getRetrievedPassagesCount());
    }
}
