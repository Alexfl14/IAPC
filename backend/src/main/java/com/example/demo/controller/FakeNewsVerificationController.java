package com.example.demo.controller;

import com.example.demo.dto.ChatResponse;
import com.example.demo.dto.EvaluationResponse;
import com.example.demo.dto.IngestionBatchResponse;
import com.example.demo.dto.SearchHit;
import com.example.demo.dto.SearchResponse;
import com.example.demo.dto.VerificationResponse;
import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.service.EvaluationService;
import com.example.demo.rag.config.service.IndexInspectionService;
import com.example.demo.rag.config.service.InternetIngestionService;
import com.example.demo.rag.config.service.PdfWatcherService;
import com.example.demo.rag.config.service.RagIngestionService;
import com.example.demo.rag.config.service.RetrievalService;
import com.example.demo.rag.config.service.SearchFilter;
import com.example.demo.service.FakeNewsVerificationService;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class FakeNewsVerificationController {
    private static final Logger log = LoggerFactory.getLogger(FakeNewsVerificationController.class);

    private final FakeNewsVerificationService verificationService;
    private final RagIngestionService ingestionService;
    private final InternetIngestionService internetService;
    private final IndexInspectionService inspectionService;
    private final RetrievalService retrievalService;
    private final EvaluationService evaluationService;
    private final PdfWatcherService watcherService;
    private final RagConfigData config;

    public FakeNewsVerificationController(FakeNewsVerificationService verificationService,
                                          RagIngestionService ingestionService,
                                          InternetIngestionService internetService,
                                          IndexInspectionService inspectionService,
                                          RetrievalService retrievalService,
                                          EvaluationService evaluationService,
                                          PdfWatcherService watcherService,
                                          RagConfigData config) {
        this.verificationService = verificationService;
        this.ingestionService = ingestionService;
        this.internetService = internetService;
        this.inspectionService = inspectionService;
        this.retrievalService = retrievalService;
        this.evaluationService = evaluationService;
        this.watcherService = watcherService;
        this.config = config;
    }

    // ------------------------------------------------------------------ verification / Q&A

    /** Optional query parameters: filter=field:op:value (repeatable), logic=and|or, rerank=true|false. */
    @PostMapping("/verify")
    public ResponseEntity<VerificationResponse> verify(@RequestBody(required = false) Map<String, Object> body,
                                                       HttpServletRequest request,
                                                       @RequestParam(value = "logic", required = false) String logic,
                                                       @RequestParam(value = "rerank", defaultValue = "true") boolean rerank) {
        String claim = firstNonNull(body, "claim", "message", "text");
        if (claim == null || claim.isBlank()) {
            return ResponseEntity.badRequest().body(
                    new VerificationResponse("", "ERROR", "LOW", "The 'claim' field is missing or empty.", null, 0, "")
            );
        }
        Filter.Expression filter = SearchFilter.toExpression(SearchFilter.parse(filterParams(request), logic));
        return ResponseEntity.ok(verificationService.verifyClaim(claim, filter, rerank));
    }

    @PostMapping("/chat")
    public ResponseEntity<ChatResponse> chat(@RequestBody(required = false) Map<String, Object> body) {
        String query = firstNonNull(body, "query", "message");
        if (query == null || query.isBlank()) {
            return ResponseEntity.badRequest().body(
                    new ChatResponse("", "The 'query' field is missing or empty.", null)
            );
        }
        return ResponseEntity.ok(verificationService.chat(query));
    }

    // ------------------------------------------------------------------ search with safe metadata filters

    /**
     * GET /api/search?query=...&filter=page:lte:5&filter=source:eq:a.pdf&logic=and
     * Fields and operators are whitelisted (see SearchFilter); anything else answers 400 with the valid fields.
     * No filter parameter = the standard unfiltered search.
     */
    @GetMapping("/search")
    public ResponseEntity<?> search(@RequestParam(value = "query", required = false) String query,
                                                 HttpServletRequest request,
                                                 @RequestParam(value = "logic", required = false) String logic,
                                                 @RequestParam(value = "topK", required = false) Integer topK,
                                                 @RequestParam(value = "rerank", defaultValue = "true") boolean rerank) {
        if (query == null || query.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "The 'query' parameter is missing or empty."));
        }
        SearchFilter.Parsed parsed = SearchFilter.parse(filterParams(request), logic);
        Filter.Expression filter = SearchFilter.toExpression(parsed);
        int k = topK == null ? config.getTopK() : Math.max(1, Math.min(topK, 50));

        List<Document> docs = retrievalService.retrieve(query, k, config.getSimilarityThreshold(), filter, rerank);
        List<SearchHit> hits = docs.stream().map(FakeNewsVerificationController::toHit).toList();
        return ResponseEntity.ok(new SearchResponse(query, parsed != null, rerank && config.getRerank().isEnabled(),
                hits.size(), hits));
    }

    // ------------------------------------------------------------------ ingestion

    /** Local PDF folder: ingests only new or changed files. */
    @PostMapping("/ingestion/sync")
    public ResponseEntity<Map<String, Object>> triggerSync() {
        log.info("Sync of the PDF folder requested via API.");
        int ingested = ingestionService.syncNow();
        return ResponseEntity.ok(Map.of(
                "status", "SUCCESS",
                "ingestedDocuments", ingested,
                "totalDocuments", inspectionService.listDocuments().size()
        ));
    }

    /** Internet: the sources configured in application.yaml. A failed source does not stop the others. */
    @PostMapping("/ingestion/internet")
    public ResponseEntity<IngestionBatchResponse> ingestInternet() {
        log.info("Internet ingestion of the configured sources requested via API.");
        return ResponseEntity.ok(internetService.ingestConfigured());
    }

    /** Internet: one ad-hoc source, body {"type": "web|pdf|repo", "url": "...", "path": "docs"}. */
    @PostMapping("/ingestion/url")
    public ResponseEntity<IngestionBatchResponse> ingestUrl(@RequestBody Map<String, String> body) {
        RagConfigData.Source source = new RagConfigData.Source();
        source.setType(body.get("type"));
        source.setUrl(body.get("url"));
        source.setPath(body.get("path"));
        log.info("Internet ingestion of {} {} requested via API.", source.getType(), source.getUrl());
        return ResponseEntity.ok(internetService.ingest(List.of(source)));
    }

    /** Internet: several ad-hoc sources as one batch, body {"sources": [{"type": "web|pdf|repo", "url": "...", "path": "docs"}]}. */
    @PostMapping("/ingestion/sources")
    public ResponseEntity<?> ingestSources(@RequestBody(required = false) Map<String, List<Map<String, String>>> body) {
        List<Map<String, String>> items = body == null ? null : body.get("sources");
        if (items == null || items.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "The 'sources' list is missing or empty."));
        }
        List<RagConfigData.Source> sources = new ArrayList<>();
        for (Map<String, String> item : items) {
            RagConfigData.Source source = new RagConfigData.Source();
            source.setType(item.get("type"));
            source.setUrl(item.get("url"));
            source.setPath(item.get("path"));
            sources.add(source);
        }
        log.info("Internet ingestion of {} source(s) requested via API.", sources.size());
        return ResponseEntity.ok(internetService.ingest(sources));
    }

    @GetMapping("/ingestion/documents")
    public ResponseEntity<List<Map<String, Object>>> documents() {
        return ResponseEntity.ok(inspectionService.listDocuments());
    }

    /** Random chunks for the manual check that extracted text is not broken or garbled. */
    @GetMapping("/ingestion/sample")
    public ResponseEntity<List<Map<String, Object>>> sample(@RequestParam(value = "n", defaultValue = "20") int n,
                                                            @RequestParam(value = "docId", required = false) String docId) {
        return ResponseEntity.ok(inspectionService.sample(n, docId));
    }

    // ------------------------------------------------------------------ reranker evaluation

    /** Runs the golden set with and without reranking and reports MRR@k, recall@k and added latency. */
    @PostMapping("/eval/rerank")
    public ResponseEntity<EvaluationResponse> evaluateRerank(@RequestParam(value = "k", defaultValue = "5") int k) {
        return ResponseEntity.ok(evaluationService.evaluate(Math.max(1, Math.min(k, 20))));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "service", "rag-backend",
                "watcherRunning", watcherService.isRunning()
        ));
    }

    // ------------------------------------------------------------------ helpers

    /** Raw values of the repeatable filter parameter (read directly: a comma inside "in" values must not split it). */
    private static List<String> filterParams(HttpServletRequest request) {
        String[] values = request.getParameterValues("filter");
        return values == null ? null : Arrays.asList(values);
    }

    private static SearchHit toHit(Document d) {
        Map<String, Object> m = d.getMetadata();
        String text = d.getText() == null ? "" : d.getText();
        return new SearchHit(
                str(m.get("doc_id")),
                num(m.get("version")),
                str(m.get("source")),
                str(m.get("source_url")),
                num(m.get("page")),
                num(m.get("chunk_index")),
                d.getScore(),
                text.length() > 400 ? text.substring(0, 400) + "..." : text);
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static Integer num(Object o) {
        return o instanceof Number n ? n.intValue() : null;
    }

    private static String firstNonNull(Map<String, Object> body, String... keys) {
        if (body == null) {
            return null;
        }
        for (String key : keys) {
            Object value = body.get(key);
            if (value != null) {
                return value.toString();
            }
        }
        return null;
    }
}
