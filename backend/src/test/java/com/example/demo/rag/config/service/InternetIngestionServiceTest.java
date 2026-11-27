package com.example.demo.rag.config.service;

import com.example.demo.TestSupport;
import com.example.demo.dto.IngestionBatchResponse;
import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.exception.RagException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Story 2, Task 1: internet ingestion (the network is replaced by a mock fetcher). */
class InternetIngestionServiceTest {

    private static final String PAGE_URL = "https://example.org/guide";
    private static final String PDF_URL = "https://example.org/files/paper.pdf";
    private static final String BAD_URL = "https://broken.example.org/page";

    private static final String HTML = """
            <html><head><title>Guide</title></head><body>
              <header><nav><a href="/">Home</a> | <a href="/about">About us</a></nav></header>
              <div class="cookie-banner">We use cookies. Accept cookies to continue.</div>
              <main>
                <h1>Retrieval guide</h1>
                <p>Retrieval augmented generation combines a search step with a language model so that answers
                   are grounded in documents. The committee reviews the documented procedure for ingestion.</p>
                <p>Chunks are embedded and stored in a vector database for similarity search and later reuse.</p>
              </main>
              <footer>Copyright 2026 Example Corp. All rights reserved. Privacy policy.</footer>
            </body></html>
            """;

    private static final String TREE = """
            {"tree":[{"path":"README.md","type":"blob"},{"path":"docs/api.md","type":"blob"},
                     {"path":"docs/img.png","type":"blob"},{"path":"src/Main.java","type":"blob"}]}
            """;

    @TempDir
    Path dir;

    TestSupport.Fixture f;
    HttpFetcher fetcher;
    InternetIngestionService service;

    @BeforeEach
    void setUp() throws Exception {
        f = new TestSupport.Fixture(dir);
        fetcher = mock(HttpFetcher.class);
        when(fetcher.getString(PAGE_URL)).thenReturn(HTML);
        when(fetcher.getBytes(PDF_URL)).thenReturn(TestSupport.pdfBytes(dir, 2, "remote"));
        when(fetcher.getString(BAD_URL)).thenThrow(new RagException("HTTP 500 for " + BAD_URL));
        when(fetcher.getString("https://api.github.com/repos/acme/tool/git/trees/HEAD?recursive=1")).thenReturn(TREE);
        when(fetcher.getString("https://raw.githubusercontent.com/acme/tool/HEAD/docs/api.md")).thenReturn("""
                ---
                title: API
                ---
                # API reference
                ![badge](https://img.shields.io/x.svg)
                The [documented procedure](https://example.org/x) describes how the committee reviews ingestion
                requests, and how chunks are written to the vector database for later similarity search by users.
                <div align="center">centered</div>
                """);
        service = new InternetIngestionService(fetcher, f.ingestion, new RagConfigData());
    }

    private static RagConfigData.Source source(String type, String url, String path) {
        RagConfigData.Source s = new RagConfigData.Source();
        s.setType(type);
        s.setUrl(url);
        s.setPath(path);
        return s;
    }

    @Test
    void ingestsWebPageRemotePdfAndRepoDocsWithUrlAndFetchDate() {
        IngestionBatchResponse result = service.ingest(List.of(
                source("web", PAGE_URL, null),
                source("pdf", PDF_URL, null),
                source("repo", "https://github.com/acme/tool", "docs")));

        assertEquals(3, result.succeeded());
        assertEquals(0, result.failed());
        assertEquals(3, f.store.values().stream().map(d -> d.getMetadata().get("doc_id")).distinct().count());
        for (Document chunk : f.store.values()) {
            assertNotNull(chunk.getMetadata().get("source_url"), "source URL must be stored");
            assertNotNull(chunk.getMetadata().get("fetch_date"), "fetch date must be stored");
            assertNotNull(chunk.getMetadata().get("doc_id"));
            assertNotNull(chunk.getMetadata().get("checksum"));
        }
        assertTrue(f.store.values().stream()
                .anyMatch(d -> "https://github.com/acme/tool/blob/HEAD/docs/api.md".equals(d.getMetadata().get("source_url"))));
    }

    @Test
    void removesNavigationFooterAndCookieBanner() {
        service.ingest(List.of(source("web", PAGE_URL, null)));

        String all = String.join(" ", f.store.values().stream().map(Document::getText).toList());
        assertTrue(all.contains("Retrieval augmented generation"));
        assertFalse(all.contains("Home"), "navigation must be removed");
        assertFalse(all.contains("About us"), "navigation must be removed");
        assertFalse(all.toLowerCase().contains("cookies"), "cookie banner must be removed");
        assertFalse(all.contains("Copyright"), "footer must be removed");
    }

    @Test
    void repoMarkdownIsCleaned() {
        service.ingest(List.of(source("repo", "https://github.com/acme/tool", "docs")));

        String all = String.join(" ", f.store.values().stream().map(Document::getText).toList());
        assertTrue(all.contains("documented procedure describes"), "link text kept, target dropped");
        assertFalse(all.contains("shields.io"), "badge images removed");
        assertFalse(all.contains("<div"), "html tags removed");
        assertFalse(all.contains("title: API"), "front matter removed");
    }

    @Test
    void oneFailedSourceIsReportedAndDoesNotStopTheBatch() {
        IngestionBatchResponse result = service.ingest(List.of(
                source("web", BAD_URL, null),
                source("web", PAGE_URL, null),
                source("pdf", PDF_URL, null)));

        assertEquals(3, result.total());
        assertEquals(2, result.succeeded());
        assertEquals(1, result.failed());
        assertEquals("FAILED", result.results().get(0).status());
        assertTrue(result.results().get(0).message().contains("HTTP 500"));
        assertEquals("OK", result.results().get(1).status());
        assertEquals("OK", result.results().get(2).status());
        assertFalse(f.store.isEmpty(), "sources after the failed one must still be ingested");
    }

    @Test
    void unknownSourceTypeFailsClearly() {
        IngestionBatchResponse result = service.ingest(List.of(source("ftp", PAGE_URL, null)));

        assertEquals(1, result.failed());
        assertTrue(result.results().get(0).message().contains("Unknown source type"));
    }

    @Test
    void ingestingTheSamePageTwiceCreatesNoDuplicates() {
        service.ingest(List.of(source("web", PAGE_URL, null)));
        int first = f.store.size();

        service.ingest(List.of(source("web", PAGE_URL, null)));

        assertEquals(first, f.store.size());
    }
}
