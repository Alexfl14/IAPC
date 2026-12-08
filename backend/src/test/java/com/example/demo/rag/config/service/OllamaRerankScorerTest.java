package com.example.demo.rag.config.service;

import com.example.demo.rag.config.exception.RagException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Reading the answer of the Qwen3-Reranker model (no Ollama needed). */
class OllamaRerankScorerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private double parse(String json) throws Exception {
        return OllamaRerankScorer.parse(mapper.readTree(json));
    }

    @Test
    void likelyYesGivesAHighScore() throws Exception {
        double score = parse("""
                {"response":"yes","logprobs":[{"token":"yes","logprob":-0.05,
                 "top_logprobs":[{"token":"yes","logprob":-0.05},{"token":"no","logprob":-3.2},{"token":"The","logprob":-9.0}]}]}
                """);

        assertTrue(score > 0.9, "score was " + score);
    }

    @Test
    void likelyNoGivesALowScore() throws Exception {
        double score = parse("""
                {"response":"no","logprobs":[{"token":"no","logprob":-0.1,
                 "top_logprobs":[{"token":"no","logprob":-0.1},{"token":"yes","logprob":-2.5}]}]}
                """);

        assertTrue(score < 0.2, "score was " + score);
    }

    @Test
    void withoutLogprobsTheGeneratedTextIsUsed() throws Exception {
        assertEquals(1.0, parse("{\"response\":\"yes\"}"));
        assertEquals(0.0, parse("{\"response\":\"No\"}"));
    }

    @Test
    void unexpectedOutputIsAnErrorSoTheRerankerFallsBack() {
        assertThrows(RagException.class, () -> parse("{\"response\":\"<think>\"}"));
    }

    @Test
    void promptUsesTheOfficialFormatWithTheEmptyThinkingBlock() {
        String prompt = OllamaRerankScorer.prompt("what is X?", "X is a thing.");

        assertTrue(prompt.contains("<Query>: what is X?"));
        assertTrue(prompt.contains("<Document>: X is a thing."));
        assertTrue(prompt.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"));
    }
}
