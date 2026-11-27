package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.data.RagConstants;
import com.example.demo.rag.config.exception.RagException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.ExtractedTextFormatter;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.ParagraphPdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * Ingestion of documents into Qdrant. PDFs from the watched folder and content fetched from the internet
 * (see {@link InternetIngestionService}) all go through {@link #ingestPages}.
 *
 * Rules:
 *  - every chunk carries doc_id, version, source, page, chunk_index, checksum (internet sources also
 *    source_url and fetch_date);
 *  - same doc_id + same checksum already stored -> skipped, so re-running creates no duplicates
 *    (chunk ids are deterministic as well);
 *  - same doc_id but a different checksum -> the new chunks are written as version + 1, then the old
 *    chunks are removed (simple replace, not atomic).
 */
@Service
public class RagIngestionService {
    private static final Logger log = LoggerFactory.getLogger(RagIngestionService.class);

    public static final String STATUS_INGESTED = "INGESTED";
    public static final String STATUS_SKIPPED = "SKIPPED_UNCHANGED";

    public record Outcome(String docId, String status, int version, int chunks) {}

    private final VectorStore vectorStore;
    private final RagConfigData ragConfigData;
    private final PdfDocumentReaderConfig pdfDocumentReaderConfig;
    private final TokenTextSplitter tokenTextSplitter;
    private final QdrantAdminClient qdrant;

    public RagIngestionService(VectorStore vectorStore,
                               RagConfigData ragConfigData,
                               TokenTextSplitter tokenTextSplitter,
                               QdrantAdminClient qdrant) {
        this.vectorStore = vectorStore;
        this.ragConfigData = ragConfigData;
        this.tokenTextSplitter = tokenTextSplitter;
        this.qdrant = qdrant;

        RagConfigData.PdfProperties pdfProps = ragConfigData.getPdf();
        this.pdfDocumentReaderConfig = PdfDocumentReaderConfig.builder()
                .withPagesPerDocument(pdfProps.getPagesPerDocument())
                .withPageExtractedTextFormatter(
                        ExtractedTextFormatter.builder()
                                .withLeftAlignment(pdfProps.isLeftAlignment())
                                .withNumberOfTopTextLinesToDelete(pdfProps.getNumberOfTopTextLinesToDelete())
                                .withNumberOfBottomTextLinesToDelete(pdfProps.getNumberOfBottomTextLinesToDelete())
                                .build()
                )
                .build();
    }

    // ------------------------------------------------------------------ local PDF folder

    public synchronized void initializeVectorStore() {
        log.info("=== Initializing Qdrant RAG store from the PDF folder ===");
        int ingested = syncNow();
        log.info("=== Init done: {} document(s) ingested ===", ingested);
    }

    /** Ingests every PDF of the watched folder that is new or changed. Returns how many were (re)ingested. */
    public synchronized int syncNow() {
        Resource[] resources = getResources();
        if (resources == null || resources.length == 0) {
            log.warn("No PDFs found at: {}", ragConfigData.getPdf().getPath());
            return 0;
        }
        int ingested = 0;
        for (Resource resource : resources) {
            String filename = resource.getFilename();
            if (filename == null || !filename.toLowerCase().endsWith(".pdf")) {
                continue;
            }
            try {
                byte[] bytes;
                try (InputStream is = resource.getInputStream()) {
                    bytes = is.readAllBytes();
                }
                List<Document> pages = readPdfPages(bytes, filename);
                Outcome outcome = ingestPages(docIdOf(filename), filename, null, null, sha256Hex(bytes), pages);
                if (STATUS_INGESTED.equals(outcome.status())) {
                    ingested++;
                }
            } catch (Exception e) {
                // One bad PDF must not stop the others.
                log.error("Could not ingest '{}': {}", filename, e.getMessage(), e);
            }
        }
        return ingested;
    }

    // ------------------------------------------------------------------ shared ingestion

    /**
     * Chunks, embeds and stores the given pages as one document.
     *
     * @param pages documents whose text is the page content and whose metadata holds the integer "page"
     * @param sourceUrl and fetchDate are null for local files
     */
    public synchronized Outcome ingestPages(String docId, String source, String sourceUrl, String fetchDate,
                                            String checksum, List<Document> pages) {
        List<QdrantAdminClient.Point> existing = qdrant.findByDocId(docId);
        for (QdrantAdminClient.Point p : existing) {
            if (checksum.equals(p.checksum())) {
                log.info("'{}' unchanged (checksum {}): skipped.", docId, checksum.substring(0, 8));
                int version = p.version() == null ? 1 : p.version();
                return new Outcome(docId, STATUS_SKIPPED, version, existing.size());
            }
        }
        int version = existing.stream().map(QdrantAdminClient.Point::version).filter(Objects::nonNull)
                .max(Integer::compare).orElse(0) + 1;
        log.info("Ingesting {} document: doc_id='{}' version={} checksum={}",
                existing.isEmpty() ? "NEW" : "CHANGED", docId, version, checksum.substring(0, 8));

        List<Document> chunks = buildChunks(pages, docId, source, sourceUrl, fetchDate, checksum, version);
        if (chunks.isEmpty()) {
            throw new RagException("'" + docId + "' produced no chunks (no extractable text).");
        }
        List<String> newIds = chunks.stream().map(Document::getId).toList();
        try {
            vectorStore.add(chunks);
        } catch (Exception e) {
            log.error("Writing '{}' to Qdrant failed: {}", docId, e.getMessage(), e);
            removeQuietly(newIds, docId);
            throw new RagException("Writing '" + docId + "' to Qdrant failed: " + e.getMessage(), e);
        }
        if (!existing.isEmpty()) {
            removeQuietly(existing.stream().map(QdrantAdminClient.Point::id).toList(), docId);
        }
        log.info("OK: doc_id='{}' version {} with {} chunks.", docId, version, chunks.size());
        return new Outcome(docId, STATUS_INGESTED, version, chunks.size());
    }

    private void removeQuietly(List<String> ids, String docId) {
        if (ids.isEmpty()) {
            return;
        }
        try {
            vectorStore.delete(ids);
        } catch (Exception e) {
            log.warn("Could not remove {} vector(s) of '{}': {}", ids.size(), docId, e.getMessage());
        }
    }

    private List<Document> buildChunks(List<Document> pages, String docId, String source, String sourceUrl,
                                       String fetchDate, String checksum, int version) {
        List<Document> cleaned = new ArrayList<>();
        for (Document page : pages) {
            String text = TextCleaner.clean(page.getText());
            if (!text.isBlank()) {
                cleaned.add(Document.builder().text(text).metadata(new HashMap<>(page.getMetadata())).build());
            }
        }
        if (cleaned.isEmpty()) {
            return List.of();
        }
        List<Document> split = applyOverlap(tokenTextSplitter.apply(cleaned));
        List<Document> chunks = new ArrayList<>(split.size());
        for (int i = 0; i < split.size(); i++) {
            Document c = split.get(i);
            Map<String, Object> metadata = new HashMap<>();
            metadata.put(RagConstants.PAGE_NUMBER, c.getMetadata().getOrDefault(RagConstants.PAGE_NUMBER, 1));
            metadata.put(RagConstants.DOC_ID, docId);
            metadata.put(RagConstants.VERSION, version);
            metadata.put(RagConstants.SOURCE, source);
            metadata.put(RagConstants.CHECKSUM, checksum);
            metadata.put(RagConstants.CHUNK_INDEX, i);
            if (sourceUrl != null) {
                metadata.put(RagConstants.SOURCE_URL, sourceUrl);
            }
            if (fetchDate != null) {
                metadata.put(RagConstants.FETCH_DATE, fetchDate);
            }
            chunks.add(Document.builder()
                    .id(chunkId(docId, checksum, i))
                    .text(c.getText())
                    .metadata(metadata)
                    .build());
        }
        return chunks;
    }

    /**
     * Spring AI's TokenTextSplitter has no overlap option, so consecutive chunks of the same page get
     * the tail (starting at a word boundary) of the previous chunk prepended.
     */
    private List<Document> applyOverlap(List<Document> chunks) {
        int overlap = ragConfigData.getChunk().getOverlap();
        if (overlap <= 0) {
            return chunks;
        }
        List<Document> out = new ArrayList<>(chunks.size());
        String previousText = null;
        Object previousPage = null;
        for (Document c : chunks) {
            String text = c.getText();
            Object page = c.getMetadata().get(RagConstants.PAGE_NUMBER);
            String merged = text;
            if (previousText != null && Objects.equals(previousPage, page)) {
                merged = overlapTail(previousText, overlap) + text;
            }
            out.add(Document.builder().text(merged).metadata(new HashMap<>(c.getMetadata())).build());
            previousText = text;
            previousPage = page;
        }
        return out;
    }

    private static String overlapTail(String text, int overlap) {
        String tail = text.length() <= overlap ? text : text.substring(text.length() - overlap);
        int firstSpace = tail.indexOf(' ');
        if (text.length() > overlap && firstSpace >= 0 && firstSpace < tail.length() - 1) {
            tail = tail.substring(firstSpace + 1);
        }
        return tail + " ";
    }

    // ------------------------------------------------------------------ PDF reading

    /** Reads a PDF page by page. Each returned document has the integer metadata "page" (the real PDF page). */
    public List<Document> readPdfPages(byte[] bytes, String filename) {
        ByteArrayResource snapshot = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        };

        List<Document> pages;
        try {
            if (RagConstants.PARAGRAPH.equalsIgnoreCase(ragConfigData.getPdf().getMode())) {
                try (var reader = new ClosingParagraphReader(snapshot, pdfDocumentReaderConfig)) {
                    pages = reader.read();
                }
            } else {
                try (var reader = new ClosingPageReader(snapshot, pdfDocumentReaderConfig)) {
                    pages = reader.read();
                }
            }
        } catch (IOException e) {
            throw new RagException("Error processing PDF pages: " + filename, e);
        }

        List<Document> out = new ArrayList<>(pages.size());
        for (int i = 0; i < pages.size(); i++) {
            Document doc = pages.get(i);
            Object readerPage = doc.getMetadata().get("page_number");
            int page = readerPage instanceof Number n ? n.intValue() : i + 1;
            Map<String, Object> meta = new HashMap<>();
            meta.put(RagConstants.PAGE_NUMBER, page);
            out.add(Document.builder().text(doc.getText()).metadata(meta).build());
        }
        return out;
    }

    // ------------------------------------------------------------------ helpers

    /** doc_id = file name without the .pdf extension. */
    static String docIdOf(String filename) {
        return filename.toLowerCase().endsWith(".pdf") ? filename.substring(0, filename.length() - 4) : filename;
    }

    static String chunkId(String docId, String checksum, int index) {
        return UUID.nameUUIDFromBytes((docId + "#" + checksum + "#" + index).getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new RagException("SHA-256 failed: " + e.getMessage(), e);
        }
    }

    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String nowIso() {
        return Instant.now().toString();
    }

    private Resource[] getResources() {
        try {
            var resolver = new PathMatchingResourcePatternResolver();
            return resolver.getResources(ragConfigData.getPdf().getPath());
        } catch (IOException e) {
            throw new RagException("Cannot resolve PDF resources: " + ragConfigData.getPdf().getPath(), e);
        }
    }

    private static final class ClosingPageReader extends PagePdfDocumentReader implements AutoCloseable {
        ClosingPageReader(Resource resource, PdfDocumentReaderConfig config) { super(resource, config); }
        @Override public void close() throws IOException { if (document != null) document.close(); }
    }

    private static final class ClosingParagraphReader extends ParagraphPdfDocumentReader implements AutoCloseable {
        ClosingParagraphReader(Resource resource, PdfDocumentReaderConfig config) { super(resource, config); }
        @Override public void close() throws IOException { if (document != null) document.close(); }
    }
}
