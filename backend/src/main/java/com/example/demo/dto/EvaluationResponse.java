package com.example.demo.dto;

import java.util.List;
import java.util.Map;

/** Golden-set evaluation: ranking quality with and without reranking, plus the latency the reranker adds. */
public record EvaluationResponse(
        int questions,
        int k,
        int topN,
        String rerankModel,
        double baselineMrr,
        double rerankedMrr,
        double baselineRecallAtK,
        double rerankedRecallAtK,
        double avgRerankMillisPerQuery,
        List<Map<String, Object>> perQuestion) {}
