package com.example.demo.rag.config.service;

import com.example.demo.TestSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Story 1, Task 1: PDF ingestion. */
class RagIngestionServiceTest {

    @TempDir
    Path dir;

    TestSupport.Fixture f;

    @BeforeEach
    void setUp() {
        f = new TestSupport.Fixture(dir);
    }

    @Test
    void ingestsPdfWithFullMetadataSchema() throws Exception {
        TestSupport.writePdf(f.pdf("alpha"), 2, "alpha-v1");

        assertEquals(1, f.ingestion.syncNow());

        assertFalse(f.store.isEmpty());
        for (Document chunk : f.store.values()) {
            Map<String, Object> m = chunk.getMetadata();
            assertEquals("alpha", m.get("doc_id"));
            assertEquals(1, m.get("version"));
            assertEquals("alpha.pdf", m.get("source"));
            assertNotNull(m.get("page"));
            assertNotNull(m.get("chunk_index"));
            assertEquals(64, ((String) m.get("checksum")).length());
        }
    }

    @Test
    void rerunningTheSameFileCreatesNoDuplicates() throws Exception {
        TestSupport.writePdf(f.pdf("alpha"), 2, "alpha-v1");
        f.ingestion.syncNow();
        int firstCount = f.store.size();

        assertEquals(0, f.ingestion.syncNow());

        assertEquals(firstCount, f.store.size());
        verify(f.vectorStore, times(1)).add(anyList());
    }

    @Test
    void changedFileReplacesTheOldChunks() throws Exception {
        TestSupport.writePdf(f.pdf("alpha"), 2, "alpha-v1");
        f.ingestion.syncNow();
        Set<String> oldIds = new HashSet<>(f.store.keySet());

        TestSupport.writePdf(f.pdf("alpha"), 4, "alpha-v2");
        assertEquals(1, f.ingestion.syncNow());

        assertEquals(4, f.store.size());
        assertTrue(f.store.values().stream().allMatch(d -> Integer.valueOf(2).equals(d.getMetadata().get("version"))));
        assertTrue(oldIds.stream().noneMatch(f.store::containsKey), "chunks of the old version must be gone");
    }

    @Test
    void failedWriteIsLoggedAndLeavesNothingBehind() throws Exception {
        TestSupport.writePdf(f.pdf("alpha"), 2, "alpha-v1");
        TestSupport.writePdf(f.pdf("beta"), 2, "beta-v1");
        // The first write stores one chunk and then fails; later writes work.
        doAnswer(inv -> {
            List<Document> docs = inv.getArgument(0);
            f.store.put(docs.get(0).getId(), docs.get(0));
            throw new RuntimeException("simulated Qdrant failure");
        }).doAnswer(inv -> {
            List<Document> docs = inv.getArgument(0);
            docs.forEach(d -> f.store.put(d.getId(), d));
            return null;
        }).when(f.vectorStore).add(anyList());

        int ingested = f.ingestion.syncNow();

        assertEquals(1, ingested, "the failing PDF must not stop the other one");
        // Whichever PDF came first failed: only the other one may be in the store, with all its chunks and no leftovers.
        long documentsInStore = f.store.values().stream().map(d -> d.getMetadata().get("doc_id")).distinct().count();
        assertEquals(1, documentsInStore, "partial chunks of the failed document must be cleaned up");
        assertEquals(2, f.store.size());
    }
}
