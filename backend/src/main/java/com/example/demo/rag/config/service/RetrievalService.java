package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.exception.RagException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The retrieval pipeline: optional validated metadata filter (null = standard flow), a wide top-N vector search,
 * and an optional rerank down to top-K.
 */
@Service
public class RetrievalService {
    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);

    private final VectorStore vectorStore;
    private final RerankerService reranker;
    private final RagConfigData config;

    public RetrievalService(VectorStore vectorStore, RerankerService reranker, RagConfigData config) {
        this.vectorStore = vectorStore;
        this.reranker = reranker;
        this.config = config;
    }

    /** @param filter validated filter expression, or null for no filter; @param rerank false forces plain vector order */
    public List<Document> retrieve(String query, int topK, double threshold, Filter.Expression filter, boolean rerank) {
        boolean doRerank = rerank && config.getRerank().isEnabled();
        if (!doRerank) {
            return vectorSearch(query, topK, threshold, filter);
        }
        int topN = Math.max(topK, config.getRerank().getTopN());
        List<Document> candidates = vectorSearch(query, topN, threshold, filter);
        if (candidates.size() <= topK) {
            return candidates;
        }
        return reranker.rerank(query, candidates, topK);
    }

    /** Plain vector search, best first. Used directly by the evaluation as the "no reranking" baseline. */
    public List<Document> vectorSearch(String query, int limit, double threshold, Filter.Expression filter) {
        try {
            SearchRequest.Builder request = SearchRequest.builder()
                    .query(query)
                    .topK(limit)
                    .similarityThreshold(threshold);
            if (filter != null) {
                request.filterExpression(filter);
            }
            List<Document> hits = vectorStore.similaritySearch(request.build());
            return hits == null ? List.of() : hits;
        } catch (Exception e) {
            log.error("Vector search failed: {}", e.getMessage(), e);
            throw new RagException("Vector search failed: " + e.getMessage(), e);
        }
    }
}
