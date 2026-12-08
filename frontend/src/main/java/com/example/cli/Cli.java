package com.example.cli;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Terminal client (no UI) for the ingestion and retrieval stories:
 * Story 1 pdfs, docs, sample | Story 2 internet, url | Story 3 search (--filter / --logic) | Story 4 verify, search, eval.
 *
 * Interactive menu:  java -jar rag-cli.jar
 * One-shot commands: pdfs | docs | internet | eval [-k 5] | url <web|pdf|repo> <url> [--path docs]
 *                    sample [-n 20] [--doc id] | search "text" [--filter f:op:v ...] [--logic and|or] [--no-rerank]
 *                    verify "claim" [--filter ...] [--logic ...] [--no-rerank]
 */
public final class Cli {

    private static final String CYAN = "\033[96m", GREEN = "\033[92m", YELLOW = "\033[93m", RED = "\033[91m",
            BOLD = "\033[1m", DIM = "\033[2m", RESET = "\033[0m";

    private static final Api api = new Api(System.getenv().getOrDefault("BACKEND_URL", "http://nginx:80/api"));
    private static final BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));

    public static void main(String[] args) {
        System.setOut(new PrintStream(System.out, true, StandardCharsets.UTF_8));
        int code;
        try {
            code = args.length == 0 ? interactive() : oneShot(args);
        } catch (IllegalArgumentException e) {
            System.out.println(YELLOW + e.getMessage() + RESET);
            code = 1;
        }
        System.exit(code);
    }

    // ------------------------------------------------------------ command line

    private static int oneShot(String[] a) {
        String cmd = a[0];
        Opts o = Opts.parse(a, 1);
        waitForBackend(15);
        return switch (cmd) {
            case "pdfs" -> pdfs();
            case "docs" -> docs();
            case "internet" -> internet();
            case "url" -> {
                if (o.words.size() < 2) {
                    throw new IllegalArgumentException("Usage: url <web|pdf|repo> <url> [--path docs]");
                }
                yield url(o.words.get(0), o.words.get(1), o.path);
            }
            case "sample" -> sample(o.n, o.doc);
            case "search" -> search(String.join(" ", o.words), o.filters, o.logic, o.rerank);
            case "verify" -> verify(String.join(" ", o.words), o.filters, o.logic, o.rerank);
            case "eval" -> eval(o.k);
            default -> throw new IllegalArgumentException("Unknown command: " + cmd
                    + " (pdfs, docs, internet, url, sample, search, verify, eval)");
        };
    }

    /** Parsed options of a one-shot command; everything that is not a flag is a word. */
    private static final class Opts {
        final List<String> words = new ArrayList<>();
        final List<String> filters = new ArrayList<>();
        String logic, path, doc;
        boolean rerank = true;
        int n = 20, k = 5;

        static Opts parse(String[] a, int from) {
            Opts o = new Opts();
            for (int i = from; i < a.length; i++) {
                switch (a[i]) {
                    case "--filter" -> o.filters.add(value(a, ++i));
                    case "--logic" -> o.logic = value(a, ++i);
                    case "--path" -> o.path = value(a, ++i);
                    case "--doc" -> o.doc = value(a, ++i);
                    case "-n" -> o.n = Integer.parseInt(value(a, ++i));
                    case "-k" -> o.k = Integer.parseInt(value(a, ++i));
                    case "--no-rerank" -> o.rerank = false;
                    default -> o.words.add(a[i]);
                }
            }
            return o;
        }

        private static String value(String[] a, int i) {
            if (i >= a.length) {
                throw new IllegalArgumentException("Missing value after " + a[i - 1]);
            }
            return a[i];
        }
    }

    // ------------------------------------------------------------ Story 1: PDFs

    private static int pdfs() {
        System.out.println("\n" + DIM + "Ingesting the PDF folder (only new or changed files are embedded)..." + RESET);
        JsonNode res = api.post("/ingestion/sync", Map.of(), 3600);
        if (Api.isError(res)) {
            return showError(res);
        }
        System.out.println(GREEN + BOLD + "Done: " + res.path("ingestedDocuments").asText("0")
                + " PDF(s) ingested or updated, " + res.path("totalDocuments").asText("?")
                + " document(s) in the index." + RESET);
        return 0;
    }

    private static int docs() {
        JsonNode res = api.get("/ingestion/documents", 60);
        if (Api.isError(res)) {
            return showError(res);
        }
        System.out.println("\n" + BOLD + "=== INDEXED DOCUMENTS (" + res.size() + ") ===" + RESET);
        System.out.println(DIM + String.format("%-52s %3s %6s  %s", "doc_id", "ver", "chunks", "source / url") + RESET);
        for (JsonNode d : res) {
            String where = d.path("source_url").asText("");
            if (where.isEmpty()) {
                where = d.path("source").asText("");
            }
            System.out.println(String.format("%-52s %3s %6s  %s", cut(d.path("doc_id").asText(""), 52),
                    d.path("version").asText(""), d.path("chunks").asText(""), where));
        }
        return 0;
    }

    private static int sample(int n, String doc) {
        String q = "/ingestion/sample?n=" + n + (doc == null ? "" : "&docId=" + enc(doc));
        JsonNode res = api.get(q, 60);
        if (Api.isError(res)) {
            return showError(res);
        }
        int i = 1;
        for (JsonNode c : res) {
            System.out.println("\n" + BOLD + String.format("[%02d] %s p.%s #%s", i++, c.path("doc_id").asText(""),
                    c.path("page").asText(""), c.path("chunk_index").asText("")) + RESET);
            System.out.println(c.path("text").asText("").replace("\n", " ")); // full text: this is the manual check
        }
        System.out.println("\n" + BOLD + res.size() + " chunk(s) sampled." + RESET);
        return 0;
    }

    // ------------------------------------------------------------ Story 2: internet

    private static int internet() {
        System.out.println("\n" + DIM + "Fetching the configured sources..." + RESET);
        JsonNode res = api.post("/ingestion/internet", Map.of(), 3600);
        if (Api.isError(res)) {
            return showError(res);
        }
        return printBatch(res);
    }

    /** Menu 2: asks for the sources one by one, then fetches them all as one batch. */
    private static int internetInteractive() {
        System.out.println(DIM + "Enter the sources one by one. Type: web, pdf or repo. Empty type = start indexing." + RESET);
        List<Map<String, String>> sources = new ArrayList<>();
        while (true) {
            String type = ask("source " + (sources.size() + 1) + " type (web/pdf/repo, Enter = start)").toLowerCase();
            if (type.isEmpty()) {
                break;
            }
            if (!List.of("web", "pdf", "repo").contains(type)) {
                System.out.println(YELLOW + "Type must be web, pdf or repo." + RESET);
                continue;
            }
            String url = ask("url");
            if (url.isEmpty()) {
                System.out.println(YELLOW + "Empty URL, source skipped." + RESET);
                continue;
            }
            Map<String, String> source = new HashMap<>();
            source.put("type", type);
            source.put("url", url);
            if (type.equals("repo")) {
                String path = ask("folder with docs (Enter = whole repo, first files only)");
                if (!path.isEmpty()) {
                    source.put("path", path);
                }
            }
            sources.add(source);
        }
        if (sources.isEmpty()) {
            System.out.println(YELLOW + "No sources entered, nothing to index." + RESET);
            return 1;
        }
        System.out.println("\n" + DIM + "Fetching " + sources.size() + " source(s) (a failed source does not stop the rest)..." + RESET);
        JsonNode res = api.post("/ingestion/sources", Map.of("sources", sources), 3600);
        if (Api.isError(res)) {
            return showError(res);
        }
        return printBatch(res);
    }

    private static int url(String type, String url, String path) {
        String kind = type == null ? "" : type.trim().toLowerCase();
        if (!List.of("web", "pdf", "repo").contains(kind) || url == null || url.isBlank()) {
            System.out.println(YELLOW + "Give a type (web, pdf or repo) and a URL." + RESET);
            return 1;
        }
        Map<String, String> body = new HashMap<>();
        body.put("type", kind);
        body.put("url", url.trim());
        if (path != null && !path.isBlank()) {
            body.put("path", path.trim());
        }
        JsonNode res = api.post("/ingestion/url", body, 3600);
        if (Api.isError(res)) {
            return showError(res);
        }
        return printBatch(res);
    }

    private static int printBatch(JsonNode res) {
        System.out.println("\n" + BOLD + "=== INTERNET INGESTION: " + res.path("succeeded").asText("0") + " ok, "
                + res.path("failed").asText("0") + " failed (of " + res.path("total").asText("0") + ") ===" + RESET);
        for (JsonNode r : res.path("results")) {
            boolean ok = "OK".equals(r.path("status").asText());
            System.out.println("  " + (ok ? GREEN + "OK    " : RED + "FAILED") + RESET + " ["
                    + String.format("%-4s", r.path("type").asText("")) + "] " + r.path("url").asText(""));
            System.out.println("         " + DIM + r.path("message").asText("") + " (" + r.path("documents").asText("0")
                    + " doc(s), " + r.path("chunks").asText("0") + " chunk(s))" + RESET);
        }
        return res.path("failed").asInt(0) == 0 ? 0 : 2;
    }

    // ------------------------------------------------------------ Story 3 and 4: search, verify, eval

    private static List<String> queryParts(List<String> filters, String logic, boolean rerank) {
        List<String> parts = new ArrayList<>();
        for (String f : filters) {
            parts.add("filter=" + enc(f));
        }
        if (logic != null && !logic.isBlank()) {
            parts.add("logic=" + enc(logic));
        }
        if (!rerank) {
            parts.add("rerank=false");
        }
        return parts;
    }

    private static int search(String text, List<String> filters, String logic, boolean rerank) {
        if (text == null || text.isBlank()) {
            System.out.println(YELLOW + "Empty query." + RESET);
            return 1;
        }
        List<String> parts = new ArrayList<>();
        parts.add("query=" + enc(text.trim()));
        parts.addAll(queryParts(filters, logic, rerank));
        long start = System.currentTimeMillis();
        JsonNode res = api.get("/search?" + String.join("&", parts), 600);
        double secs = (System.currentTimeMillis() - start) / 1000.0;
        if (Api.isError(res)) {
            return showError(res);
        }
        System.out.println("\n" + BOLD + res.path("count").asText("0") + " hit(s)" + RESET
                + String.format(" in %.1fs (filter: %s, rerank: %s)", secs,
                res.path("filtered").asBoolean() ? "yes" : "no", res.path("reranked").asBoolean() ? "yes" : "no"));
        int i = 1;
        for (JsonNode h : res.path("hits")) {
            System.out.println("\n" + BOLD + "[" + i++ + "] " + h.path("docId").asText("") + RESET + " v"
                    + h.path("version").asText("") + " p." + h.path("page").asText("") + " #" + h.path("chunkIndex").asText(""));
            if (!h.path("sourceUrl").asText("").isEmpty()) {
                System.out.println("    " + CYAN + h.path("sourceUrl").asText() + RESET);
            }
            System.out.println("    " + DIM + cut(h.path("text").asText("").replace("\n", " "), 200) + RESET);
        }
        return 0;
    }

    private static int verify(String claim, List<String> filters, String logic, boolean rerank) {
        if (claim == null || claim.isBlank()) {
            System.out.println(YELLOW + "Empty claim." + RESET);
            return 1;
        }
        List<String> parts = queryParts(filters, logic, rerank);
        String endpoint = "/verify" + (parts.isEmpty() ? "" : "?" + String.join("&", parts));
        System.out.println("\n" + DIM + "Retrieving and reasoning with Ollama (can take a while on CPU)..." + RESET);
        long start = System.currentTimeMillis();
        JsonNode res = api.post(endpoint, Map.of("claim", claim.trim()), 900);
        double secs = (System.currentTimeMillis() - start) / 1000.0;
        if (Api.isError(res)) {
            return showError(res);
        }
        System.out.println("VERDICT:  " + BOLD + res.path("verdict").asText("") + RESET
                + "  (confidence " + res.path("confidence").asText("") + ")");
        System.out.println(String.format("PASSAGES: %s retrieved, %.1fs", res.path("retrievedPassagesCount").asText("0"), secs));
        System.out.println("\n" + res.path("explanation").asText("") + "\n");
        for (JsonNode s : res.path("sources")) {
            System.out.println("  - " + GREEN + s.asText() + RESET);
        }
        return 0;
    }

    private static int eval(int k) {
        System.out.println("\n" + DIM + "Running the golden set with and without reranking "
                + "(one model call per candidate: slow on CPU)..." + RESET);
        JsonNode res = api.post("/eval/rerank?k=" + k, Map.of(), 7200);
        if (Api.isError(res)) {
            return showError(res);
        }
        String kk = res.path("k").asText();
        System.out.println("\n" + BOLD + "=== RERANKER EVALUATION (" + res.path("questions").asText() + " questions, top-"
                + res.path("topN").asText() + " -> top-" + kk + ") ===" + RESET);
        System.out.println("Reranker model:      " + res.path("rerankModel").asText());
        System.out.println("MRR@" + kk + ":             " + res.path("baselineMrr").asText() + " -> "
                + res.path("rerankedMrr").asText() + "  (no rerank -> rerank)");
        System.out.println("Recall@" + kk + ":          " + res.path("baselineRecallAtK").asText() + " -> "
                + res.path("rerankedRecallAtK").asText());
        System.out.println("Added latency:       " + res.path("avgRerankMillisPerQuery").asText() + " ms per query");
        System.out.println("\n" + DIM + String.format("%-58s %5s %6s %7s", "question", "base", "rerank", "ms") + RESET);
        for (JsonNode r : res.path("perQuestion")) {
            System.out.println(String.format("%-58s %5s %6s %7s", cut(r.path("question").asText(""), 58),
                    r.path("baselineRank").asText(""), r.path("rerankedRank").asText(""), r.path("rerankMs").asText("")));
        }
        return 0;
    }

    // ------------------------------------------------------------ helpers

    private static int showError(JsonNode res) {
        System.out.println(RED + "Error: " + res.path("error").asText() + RESET);
        JsonNode valid = res.path("validFields");
        if (valid.isObject()) {
            System.out.println(BOLD + "Valid filter fields and operators:" + RESET);
            valid.fields().forEachRemaining(e -> {
                List<String> ops = new ArrayList<>();
                e.getValue().forEach(op -> ops.add(op.asText()));
                System.out.println(String.format("  %-12s %s", e.getKey(), String.join(", ", ops)));
            });
            if (res.has("syntax")) {
                System.out.println(DIM + res.path("syntax").asText() + RESET);
            }
        }
        if (res.has("details")) {
            System.out.println(DIM + cut(res.path("details").asText(), 300) + RESET);
        }
        return 1;
    }

    private static void waitForBackend(int attempts) {
        System.out.println(DIM + "Checking backend (" + api.base() + ")..." + RESET);
        for (int i = 1; i <= attempts; i++) {
            if ("UP".equals(api.get("/health", 5).path("status").asText())) {
                System.out.println(GREEN + "[OK] Backend reachable." + RESET + "\n");
                return;
            }
            sleep(2000);
            System.out.println(DIM + "Waiting for backend (" + i + "/" + attempts + ")..." + RESET);
        }
        System.out.println(YELLOW + "[WARN] Backend not answering yet, continuing anyway." + RESET + "\n");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    // ------------------------------------------------------------ menu

    /** Reads one line; null on end of input (Ctrl+D / Ctrl+Z). */
    private static String prompt(String label) {
        System.out.print(CYAN + label + "> " + RESET);
        System.out.flush();
        try {
            return in.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static String ask(String label) {
        String s = prompt(label);
        return s == null ? "" : s.trim();
    }

    private static int interactive() {
        System.out.println(CYAN + BOLD + "=".repeat(60));
        System.out.println("   RAG INGESTION AND RETRIEVAL (Qdrant + local Ollama)");
        System.out.println("=".repeat(60) + RESET);
        waitForBackend(30);
        while (true) {
            System.out.println("\n" + BOLD + "MENU" + RESET);
            String[] items = {
                    "Ingest the local PDF folder",
                    "Ingest internet sources (you enter them: web page, remote PDF, repo docs)",
                    "Ingest one URL",
                    "List indexed documents",
                    "Sample 20 random chunks (text quality check)",
                    "Verify a claim",
                    "Evaluate the reranker on the golden set"};
            for (int i = 0; i < items.length; i++) {
                System.out.println("  " + CYAN + "[" + (i + 1) + "]" + RESET + " " + items[i]);
            }
            System.out.println("  " + CYAN + "[0]" + RESET + " Exit");
            String choice = prompt("\nChoose [0-7]");
            if (choice == null) {
                System.out.println();
                return 0;
            }
            switch (choice.trim()) {
                case "1" -> pdfs();
                case "2" -> internetInteractive();
                case "3" -> url(ask("type (web/pdf/repo)"), ask("url"), ask("folder with docs (repo only, Enter to skip)"));
                case "4" -> docs();
                case "5" -> sample(20, null);
                case "6" -> verify(ask("claim"), List.of(), null, true); // reranking follows RERANK_ENABLED in .env
                case "7" -> eval(5);
                case "0", "q", "quit", "exit" -> {
                    System.out.println(GREEN + "Bye!" + RESET);
                    return 0;
                }
                default -> System.out.println(YELLOW + "Invalid option." + RESET);
            }
        }
    }

}
