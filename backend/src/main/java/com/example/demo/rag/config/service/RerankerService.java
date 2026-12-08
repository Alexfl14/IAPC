package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.exception.RagException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Story 4, Task 1: reranker. A Qwen3-Reranker model (served by Ollama, see {@link OllamaRerankScorer}) scores each
 * candidate passage for the question, and the candidates are sorted by that score (ties keep the vector-search order).
 * The model is pinned in .env (RERANKER_MODEL, a full tag such as dengcao/Qwen3-Reranker-0.6B:F16).
 * If anything fails, the original order is kept.
 */
@Service
public class RerankerService {
    private static final Logger log = LoggerFactory.getLogger(RerankerService.class);

    private final BiFunction<String, String, Double> scorer;
    private final RagConfigData config;
    private final String model;

    @Autowired
    public RerankerService(OllamaRerankScorer ollama, RagConfigData config) {
        this(ollama::score, config, config.getRerank().getModel());
    }

    /** For tests: the scoring call is a plain function (query, passage) -> relevance, higher = more relevant. */
    public RerankerService(BiFunction<String, String, Double> scorer, RagConfigData config, String model) {
        this.scorer = scorer;
        this.config = config;
        this.model = model;
    }

    public String modelName() {
        return model;
    }

    /** Reorders the candidates by relevance and keeps the best topK. On any failure: the first topK in the original order. */
    public List<Document> rerank(String query, List<Document> candidates, int topK) {
        if (candidates.size() <= 1) {
            return candidates;
        }
        long start = System.currentTimeMillis();
        try {
            List<Scored> scored = new ArrayList<>(candidates.size());
            for (int i = 0; i < candidates.size(); i++) {
                scored.add(new Scored(candidates.get(i), score(query, candidates.get(i)), i));
            }
            scored.sort((a, b) -> {
                int byScore = Double.compare(b.score, a.score);
                return byScore != 0 ? byScore : Integer.compare(a.position, b.position);
            });
            List<Document> result = scored.stream().limit(topK).map(s -> s.doc).toList();
            log.info("Reranked {} candidates to {} with {} in {} ms.", candidates.size(), result.size(), model,
                    System.currentTimeMillis() - start);
            return result;
        } catch (Exception e) {
            log.warn("Reranker failed ({}). Keeping the original order.", e.getMessage());
            return candidates.stream().limit(topK).toList();
        }
    }

    private double score(String query, Document doc) {
        String text = doc.getText() == null ? "" : doc.getText();
        int max = config.getRerank().getMaxPassageChars();
        if (text.length() > max) {
            text = text.substring(0, max);
        }
        Double score = scorer.apply(query, text);
        if (score == null) {
            throw new RagException("The reranker returned no score.");
        }
        return score;
    }

    private record Scored(Document doc, double score, int position) {}
}
