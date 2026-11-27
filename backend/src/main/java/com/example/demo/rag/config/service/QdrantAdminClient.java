package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.exception.RagException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small read-only helper on Qdrant's REST API. The Spring AI VectorStore interface can add, delete and
 * search, but it cannot list points, which ingestion (skip / replace) and chunk sampling need.
 */
@Component
public class QdrantAdminClient {

    public record Point(String id, String docId, Integer version, String source, Integer page,
                        Integer chunkIndex, String checksum, String sourceUrl, String text) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper = new ObjectMapper();
    private final String baseUrl;
    private final String collection;

    public QdrantAdminClient(RagConfigData config,
                             @Value("${spring.ai.vectorstore.qdrant.collection-name}") String collection) {
        this.baseUrl = config.getQdrantRestUrl().replaceAll("/+$", "");
        this.collection = collection;
    }

    /** Every point in the collection (without vectors). The text is only included when asked for. */
    public List<Point> scrollAll(boolean withText) {
        return scroll(null, withText);
    }

    /** Every point of one document (any version), without text. Empty when the doc_id is unknown. */
    public List<Point> findByDocId(String docId) {
        Map<String, Object> filter = Map.of("must",
                List.of(Map.of("key", "doc_id", "match", Map.of("value", docId))));
        return scroll(filter, false);
    }

    @SuppressWarnings("unchecked")
    private List<Point> scroll(Map<String, Object> filter, boolean withText) {
        List<Point> out = new ArrayList<>();
        Object offset = null;
        do {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("limit", 256);
            body.put("with_vector", false);
            body.put("with_payload", withText
                    ? Boolean.TRUE
                    : Map.of("include", List.of("doc_id", "version", "source", "page", "chunk_index",
                            "checksum", "source_url")));
            if (filter != null) {
                body.put("filter", filter);
            }
            if (offset != null) {
                body.put("offset", offset);
            }
            Map<String, Object> result = post("/points/scroll", body);
            List<Map<String, Object>> points = (List<Map<String, Object>>) result.get("points");
            if (points != null) {
                for (Map<String, Object> p : points) {
                    out.add(toPoint(p));
                }
            }
            offset = result.get("next_page_offset");
        } while (offset != null);
        return out;
    }

    @SuppressWarnings("unchecked")
    private Point toPoint(Map<String, Object> p) {
        Map<String, Object> payload = (Map<String, Object>) p.getOrDefault("payload", Map.of());
        return new Point(
                String.valueOf(p.get("id")),
                str(payload.get("doc_id")),
                toInt(payload.get("version")),
                str(payload.get("source")),
                toInt(payload.get("page")),
                toInt(payload.get("chunk_index")),
                str(payload.get("checksum")),
                str(payload.get("source_url")),
                str(payload.get("doc_content")));
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static Integer toInt(Object o) {
        return o instanceof Number n ? n.intValue() : null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> post(String path, Map<String, Object> body) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/collections/" + collection + path))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                // Collection not created yet (nothing ingested so far): same as "no points".
                return Map.of("points", List.of());
            }
            if (response.statusCode() / 100 != 2) {
                throw new RagException("Qdrant REST " + path + " returned HTTP " + response.statusCode() + ": " + response.body());
            }
            Map<String, Object> root = mapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
            return (Map<String, Object>) root.get("result");
        } catch (IOException e) {
            throw new RagException("Qdrant REST call " + path + " failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RagException("Qdrant REST call " + path + " interrupted", e);
        }
    }
}
