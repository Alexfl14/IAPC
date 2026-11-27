package com.example.demo.rag.config.service;

import com.example.demo.dto.EvaluationResponse;
import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.data.RagConstants;
import com.example.demo.rag.config.exception.RagException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.*;

/**
 * Story 4, Task 1: measures what the reranker changes on a golden set (eval/golden-set.json:
 * question + the doc_id that should be found). For each question the same top-N candidates are
 * ranked twice: in vector order (baseline) and reranked; both are cut to top-k and compared by
 * MRR@k and recall@k at document level.
 */
@Service
public class EvaluationService {
    private static final Logger log = LoggerFactory.getLogger(EvaluationService.class);

    private final RetrievalService retrieval;
    private final RerankerService reranker;
    private final RagConfigData config;
    private final ObjectMapper mapper = new ObjectMapper();

    public EvaluationService(RetrievalService retrieval, RerankerService reranker, RagConfigData config) {
        this.retrieval = retrieval;
        this.reranker = reranker;
        this.config = config;
    }

    public EvaluationResponse evaluate(int k) {
        List<Map<String, String>> golden = loadGoldenSet();
        int topN = Math.max(k, config.getRerank().getTopN());

        double baseMrr = 0, rerankMrr = 0, baseHits = 0, rerankHits = 0;
        long rerankMillis = 0;
        List<Map<String, Object>> perQuestion = new ArrayList<>();

        for (Map<String, String> item : golden) {
            String question = item.get("question");
            String expected = item.get("expectedDocId");

            List<Document> candidates = retrieval.vectorSearch(question, topN, 0.0, null);
            List<Document> baseline = candidates.stream().limit(k).toList();

            long start = System.currentTimeMillis();
            List<Document> reranked = reranker.rerank(question, candidates, k);
            long elapsed = System.currentTimeMillis() - start;
            rerankMillis += elapsed;

            double baseRr = reciprocalRank(docIds(baseline), expected);
            double rerankRr = reciprocalRank(docIds(reranked), expected);
            baseMrr += baseRr;
            rerankMrr += rerankRr;
            baseHits += baseRr > 0 ? 1 : 0;
            rerankHits += rerankRr > 0 ? 1 : 0;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("question", question);
            row.put("expectedDocId", expected);
            row.put("baselineRank", baseRr > 0 ? (int) Math.round(1 / baseRr) : null);
            row.put("rerankedRank", rerankRr > 0 ? (int) Math.round(1 / rerankRr) : null);
            row.put("rerankMs", elapsed);
            perQuestion.add(row);
        }

        int n = Math.max(1, golden.size());
        EvaluationResponse response = new EvaluationResponse(golden.size(), k, topN, reranker.modelName(),
                round(baseMrr / n), round(rerankMrr / n), round(baseHits / n), round(rerankHits / n),
                round((double) rerankMillis / n), perQuestion);
        log.info("Evaluation on {} questions (k={}, topN={}): MRR {} -> {}, recall@k {} -> {}, +{} ms per query.",
                golden.size(), k, topN, response.baselineMrr(), response.rerankedMrr(),
                response.baselineRecallAtK(), response.rerankedRecallAtK(), response.avgRerankMillisPerQuery());
        return response;
    }

    /** 1 / rank of the first hit for the expected document, 0 when it is not in the list. */
    static double reciprocalRank(List<String> docIds, String expected) {
        int index = docIds.indexOf(expected);
        return index < 0 ? 0 : 1.0 / (index + 1);
    }

    private static List<String> docIds(List<Document> docs) {
        return docs.stream().map(d -> String.valueOf(d.getMetadata().get(RagConstants.DOC_ID))).toList();
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private List<Map<String, String>> loadGoldenSet() {
        try (InputStream in = new ClassPathResource("eval/golden-set.json").getInputStream()) {
            return mapper.readValue(in, new TypeReference<List<Map<String, String>>>() {});
        } catch (Exception e) {
            throw new RagException("Could not read eval/golden-set.json: " + e.getMessage(), e);
        }
    }
}
