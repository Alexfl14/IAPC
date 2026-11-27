package com.example.demo.rag.config.service;

import com.example.demo.dto.IngestionBatchResponse;
import com.example.demo.dto.SourceResult;
import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.data.RagConstants;
import com.example.demo.rag.config.exception.RagException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story 2, Task 1: ingests a web page, a remote PDF and the docs of a GitHub repository.
 * Every chunk gets source_url and fetch_date next to the standard metadata.
 * A failing source is logged and reported, and the rest of the batch carries on.
 */
@Service
public class InternetIngestionService {
    private static final Logger log = LoggerFactory.getLogger(InternetIngestionService.class);
    private static final Pattern GITHUB = Pattern.compile("^https?://github\\.com/([^/]+)/([^/#?]+?)(?:\\.git)?/?$");

    private final HttpFetcher fetcher;
    private final RagIngestionService ingestion;
    private final RagConfigData config;
    private final ObjectMapper mapper = new ObjectMapper();

    public InternetIngestionService(HttpFetcher fetcher, RagIngestionService ingestion, RagConfigData config) {
        this.fetcher = fetcher;
        this.ingestion = ingestion;
        this.config = config;
    }

    /** Ingests the sources listed in application.yaml (app.rag.internet.sources). */
    public IngestionBatchResponse ingestConfigured() {
        return ingest(config.getInternet().getSources());
    }

    public IngestionBatchResponse ingest(List<RagConfigData.Source> sources) {
        List<SourceResult> results = new ArrayList<>();
        for (RagConfigData.Source source : sources) {
            results.add(ingestOne(source));
        }
        int failed = (int) results.stream().filter(r -> "FAILED".equals(r.status())).count();
        log.info("Internet ingestion finished: {} source(s), {} ok, {} failed.",
                results.size(), results.size() - failed, failed);
        return new IngestionBatchResponse(results.size(), results.size() - failed, failed, results);
    }

    SourceResult ingestOne(RagConfigData.Source source) {
        String type = source.getType() == null ? "" : source.getType().toLowerCase(Locale.ROOT);
        String url = source.getUrl();
        try {
            if (url == null || url.isBlank()) {
                throw new RagException("Source has no url.");
            }
            String fetchDate = RagIngestionService.nowIso();
            List<RagIngestionService.Outcome> outcomes = switch (type) {
                case "web" -> List.of(ingestWeb(url, fetchDate));
                case "pdf" -> List.of(ingestRemotePdf(url, fetchDate));
                case "repo" -> ingestRepoDocs(url, source.getPath(), fetchDate);
                default -> throw new RagException("Unknown source type '" + source.getType() + "' (use web, pdf or repo).");
            };
            int chunks = outcomes.stream().mapToInt(RagIngestionService.Outcome::chunks).sum();
            long fresh = outcomes.stream().filter(o -> RagIngestionService.STATUS_INGESTED.equals(o.status())).count();
            String message = fresh + " ingested, " + (outcomes.size() - fresh) + " unchanged";
            log.info("Source OK [{}] {}: {}", type, url, message);
            return new SourceResult(type, url, "OK", message, outcomes.size(), chunks);
        } catch (Exception e) {
            log.error("Source FAILED [{}] {}: {}", type, url, e.getMessage());
            return new SourceResult(type, url, "FAILED", String.valueOf(e.getMessage()), 0, 0);
        }
    }

    // ------------------------------------------------------------------ web page

    private RagIngestionService.Outcome ingestWeb(String url, String fetchDate) {
        String html = fetcher.getString(url);
        HtmlExtractor.Extracted page = HtmlExtractor.extract(html, url);
        String text = TextCleaner.clean(page.text());
        if (text.isBlank()) {
            throw new RagException("No readable content found at " + url);
        }
        return ingestion.ingestPages(slug(url), hostOf(url), url, fetchDate, RagIngestionService.sha256Hex(text),
                List.of(page(text)));
    }

    // ------------------------------------------------------------------ remote PDF

    private RagIngestionService.Outcome ingestRemotePdf(String url, String fetchDate) {
        byte[] bytes = fetcher.getBytes(url);
        String filename = lastSegment(url);
        List<Document> pages = ingestion.readPdfPages(bytes, filename);
        return ingestion.ingestPages(slug(url), filename, url, fetchDate, RagIngestionService.sha256Hex(bytes), pages);
    }

    // ------------------------------------------------------------------ repository docs

    private List<RagIngestionService.Outcome> ingestRepoDocs(String repoUrl, String folder, String fetchDate) {
        Matcher m = GITHUB.matcher(repoUrl.trim());
        if (!m.matches()) {
            throw new RagException("Only GitHub repositories are supported (https://github.com/owner/repo): " + repoUrl);
        }
        String owner = m.group(1);
        String repo = m.group(2);

        List<String> files = listDocFiles(owner, repo, folder);
        if (files.isEmpty()) {
            throw new RagException("No markdown docs found in " + repoUrl + (folder == null ? "" : " under '" + folder + "'"));
        }
        List<RagIngestionService.Outcome> outcomes = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (String path : files) {
            try {
                String raw = fetcher.getString("https://raw.githubusercontent.com/" + owner + "/" + repo + "/HEAD/"
                        + path.replace(" ", "%20"));
                String text = TextCleaner.clean(MarkdownCleaner.clean(raw));
                if (text.isBlank()) {
                    throw new RagException("empty after cleaning");
                }
                outcomes.add(ingestion.ingestPages(slug(owner + "-" + repo + "-" + path), owner + "/" + repo + "/" + path,
                        "https://github.com/" + owner + "/" + repo + "/blob/HEAD/" + path, fetchDate,
                        RagIngestionService.sha256Hex(text), List.of(page(text))));
            } catch (Exception e) {
                log.warn("Repo file {} skipped: {}", path, e.getMessage());
                errors.add(path + ": " + e.getMessage());
            }
        }
        if (outcomes.isEmpty()) {
            throw new RagException("None of the repo docs could be ingested: " + String.join("; ", errors));
        }
        return outcomes;
    }

    private List<String> listDocFiles(String owner, String repo, String folder) {
        try {
            String json = fetcher.getString("https://api.github.com/repos/" + owner + "/" + repo + "/git/trees/HEAD?recursive=1");
            JsonNode tree = mapper.readTree(json).path("tree");
            String prefix = folder == null || folder.isBlank() ? "" : folder.replaceAll("^/+|/+$", "") + "/";
            List<String> paths = new ArrayList<>();
            for (JsonNode node : tree) {
                String path = node.path("path").asText();
                String lower = path.toLowerCase(Locale.ROOT);
                if ("blob".equals(node.path("type").asText()) && path.startsWith(prefix)
                        && (lower.endsWith(".md") || lower.endsWith(".mdx"))) {
                    paths.add(path);
                }
            }
            Collections.sort(paths);
            int max = Math.max(1, config.getInternet().getRepoMaxFiles());
            return paths.size() > max ? new ArrayList<>(paths.subList(0, max)) : paths;
        } catch (RagException e) {
            throw e;
        } catch (Exception e) {
            throw new RagException("Could not read the file list of " + owner + "/" + repo + ": " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static Document page(String text) {
        Map<String, Object> meta = new HashMap<>();
        meta.put(RagConstants.PAGE_NUMBER, 1);
        return Document.builder().text(text).metadata(meta).build();
    }

    /** Stable doc_id from a URL or path: "https://a.b/c d" -> "a-b-c-d". */
    static String slug(String value) {
        String s = value.replaceFirst("^[a-zA-Z]+://", "").replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.length() > 100 ? s.substring(0, 100) : s;
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? url : host;
        } catch (Exception e) {
            return url;
        }
    }

    private static String lastSegment(String url) {
        String path = url;
        try {
            path = URI.create(url).getPath();
        } catch (Exception ignored) {
            // keep the raw url
        }
        String[] parts = path == null ? new String[0] : path.split("/");
        String last = parts.length == 0 ? "" : parts[parts.length - 1];
        return last.isBlank() ? slug(url) + ".pdf" : last;
    }
}
