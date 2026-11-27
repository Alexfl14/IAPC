package com.example.demo.rag.config.service;

import org.springframework.stereotype.Service;

import java.util.*;

/** Read-only views on what is in Qdrant: the document list and random chunks for the manual text check. */
@Service
public class IndexInspectionService {

    private final QdrantAdminClient qdrant;

    public IndexInspectionService(QdrantAdminClient qdrant) {
        this.qdrant = qdrant;
    }

    /** One row per doc_id: version, number of chunks, source and (for internet sources) the URL. */
    public List<Map<String, Object>> listDocuments() {
        Map<String, Map<String, Object>> byDoc = new TreeMap<>();
        for (QdrantAdminClient.Point p : qdrant.scrollAll(false)) {
            String id = p.docId() == null ? "(no doc_id)" : p.docId();
            Map<String, Object> row = byDoc.computeIfAbsent(id, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("doc_id", k);
                m.put("version", p.version());
                m.put("source", p.source());
                m.put("source_url", p.sourceUrl());
                m.put("chunks", 0);
                return m;
            });
            row.put("chunks", (Integer) row.get("chunks") + 1);
        }
        return new ArrayList<>(byDoc.values());
    }

    /** n random chunks (optionally of one document), with their full text. */
    public List<Map<String, Object>> sample(int n, String docId) {
        List<QdrantAdminClient.Point> pool = new ArrayList<>();
        for (QdrantAdminClient.Point p : qdrant.scrollAll(true)) {
            if (docId == null || docId.isBlank() || docId.equals(p.docId())) {
                pool.add(p);
            }
        }
        Collections.shuffle(pool);
        List<Map<String, Object>> out = new ArrayList<>();
        for (QdrantAdminClient.Point p : pool.subList(0, Math.min(Math.max(n, 1), pool.size()))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("doc_id", p.docId());
            m.put("version", p.version());
            m.put("page", p.page());
            m.put("chunk_index", p.chunkIndex());
            m.put("source_url", p.sourceUrl());
            m.put("text", p.text());
            out.add(m);
        }
        return out;
    }
}
