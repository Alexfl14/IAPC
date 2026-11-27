package com.example.demo;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.service.QdrantAdminClient;
import com.example.demo.rag.config.service.RagIngestionService;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Shared helpers: an in-memory stand-in for Qdrant, a PDF generator and a ready-wired ingestion service. */
public final class TestSupport {
    private TestSupport() {}

    private static final String FILLER =
            "The committee reviews the documented procedure for ingestion while the quick brown fox jumps over the lazy dog. ";

    /** Everything the ingestion tests need, wired the same way Spring wires it, with Qdrant replaced by a map. */
    public static final class Fixture {
        public final Map<String, Document> store = new ConcurrentHashMap<>();
        public final VectorStore vectorStore;
        public final QdrantAdminClient qdrant;
        public final RagConfigData config;
        public final RagIngestionService ingestion;
        public final Path dir;

        public Fixture(Path dir) {
            this.dir = dir;
            this.config = new RagConfigData();
            config.getPdf().setPath("file:" + dir.toAbsolutePath().toString().replace('\\', '/') + "/*.pdf");

            this.vectorStore = inMemoryStore(store);
            this.qdrant = mock(QdrantAdminClient.class);
            when(qdrant.scrollAll(anyBoolean())).thenAnswer(inv -> pointsOf(store, null));
            when(qdrant.findByDocId(anyString())).thenAnswer(inv -> pointsOf(store, inv.getArgument(0)));
            this.ingestion = new RagIngestionService(vectorStore, config, splitter(config.getChunk()), qdrant);
        }

        public Path pdf(String name) {
            return dir.resolve(name + ".pdf");
        }
    }

    /** add / delete-by-id / similaritySearch (returns everything stored) on top of a plain map. */
    public static VectorStore inMemoryStore(Map<String, Document> backing) {
        VectorStore store = mock(VectorStore.class);
        doAnswer(inv -> {
            List<Document> docs = inv.getArgument(0);
            docs.forEach(d -> backing.put(d.getId(), d));
            return null;
        }).when(store).add(anyList());
        doAnswer(inv -> {
            List<String> ids = inv.getArgument(0);
            ids.forEach(backing::remove);
            return null;
        }).when(store).delete(anyList());
        when(store.similaritySearch(any(SearchRequest.class)))
                .thenAnswer(inv -> new ArrayList<>(backing.values()));
        return store;
    }

    /** What the Qdrant REST helper would return: points of one document, or all points when docId is null. */
    public static List<QdrantAdminClient.Point> pointsOf(Map<String, Document> store, String docId) {
        List<QdrantAdminClient.Point> points = new ArrayList<>();
        for (Document d : store.values()) {
            Map<String, Object> m = d.getMetadata();
            if (docId != null && !docId.equals(m.get("doc_id"))) {
                continue;
            }
            points.add(new QdrantAdminClient.Point(
                    d.getId(),
                    (String) m.get("doc_id"),
                    m.get("version") instanceof Number v ? v.intValue() : null,
                    (String) m.get("source"),
                    m.get("page") instanceof Number p ? p.intValue() : null,
                    m.get("chunk_index") instanceof Number c ? c.intValue() : null,
                    (String) m.get("checksum"),
                    (String) m.get("source_url"),
                    d.getText()));
        }
        return points;
    }

    public static TokenTextSplitter splitter(RagConfigData.ChunkProperties c) {
        return TokenTextSplitter.builder()
                .withChunkSize(c.getSize())
                .withMinChunkSizeChars(c.getMinChunkSize())
                .withMinChunkLengthToEmbed(c.getMinChunkToEmbed())
                .withMaxNumChunks(c.getMaxNumChunks())
                .withKeepSeparator(c.isKeepSeparator())
                .build();
    }

    /** Writes a real PDF with the given number of pages (about 330 characters of text per page). */
    public static void writePdf(Path file, int pages, String tag) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int p = 1; p <= pages; p++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 11);
                    cs.setLeading(14f);
                    cs.newLineAtOffset(50, 720);
                    for (String line : wrap(tag + " page " + p + ". " + FILLER.repeat(3), 80)) {
                        cs.showText(line);
                        cs.newLine();
                    }
                    cs.endText();
                }
            }
            doc.save(file.toFile());
        }
    }

    /** Same as writePdf, but returns the bytes (for tests that serve a "remote" PDF). */
    public static byte[] pdfBytes(Path scratchDir, int pages, String tag) throws IOException {
        Path file = scratchDir.resolve("bytes-" + tag + ".pdf.tmp");
        writePdf(file, pages, tag);
        return Files.readAllBytes(file);
    }

    private static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() + word.length() + 1 > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }
}
