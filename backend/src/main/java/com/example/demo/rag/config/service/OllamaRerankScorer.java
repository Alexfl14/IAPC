package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.exception.RagException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;

/**
 * Scores one (question, passage) pair with a Qwen3-Reranker model served by Ollama
 * (e.g. dengcao/Qwen3-Reranker-0.6B:F16, see app.rag.rerank.model).
 *
 * Qwen3-Reranker is a yes/no judge: it is asked whether the document answers the query, and the relevance is
 * P("yes") against P("no") at the first generated token. Ollama has no dedicated rerank endpoint, so this calls
 * /api/generate in raw mode (our own prompt in the model's official format, no chat template) and reads the
 * token log-probabilities. If an Ollama version returns no log-probabilities, the generated "yes" / "no" text
 * is used instead (1 or 0).
 */
@Component
public class OllamaRerankScorer {

    private static final String SYSTEM = "Judge whether the Document meets the requirements based on the Query and the "
            + "Instruct provided. Note that the answer can only be \"yes\" or \"no\".";
    private static final String INSTRUCTION =
            "Given a question about scientific papers, retrieve passages that answer the question";

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final ObjectMapper mapper = new ObjectMapper();
    private final String baseUrl;
    private final RagConfigData config;

    public OllamaRerankScorer(@Value("${spring.ai.ollama.base-url}") String baseUrl, RagConfigData config) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.config = config;
    }

    /** Relevance of the passage for the query, from 0 (no) to 1 (yes). Throws RagException when Ollama or the model fails. */
    public double score(String query, String passage) {
        String model = config.getRerank().getModel();
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", model);
            body.put("prompt", prompt(query, passage));
            body.put("raw", true);
            body.put("stream", false);
            body.put("logprobs", true);
            body.put("top_logprobs", 20);
            body.put("keep_alive", "10m");
            ObjectNode options = body.putObject("options");
            options.put("temperature", 0);
            options.put("num_predict", 1);

            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/generate"))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(120))
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RagException("Ollama answered HTTP " + response.statusCode() + " for the reranker model '"
                        + model + "' (is it pulled?): " + cut(response.body()));
            }
            return parse(mapper.readTree(response.body()));
        } catch (RagException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RagException("The reranker call was interrupted.", e);
        } catch (Exception e) {
            throw new RagException("The reranker call to Ollama failed: " + e.getMessage(), e);
        }
    }

    /** The official Qwen3-Reranker prompt, with the (empty) thinking block the model expects before its answer. */
    static String prompt(String query, String passage) {
        return "<|im_start|>system\n" + SYSTEM + "<|im_end|>\n"
                + "<|im_start|>user\n<Instruct>: " + INSTRUCTION + "\n<Query>: " + query + "\n<Document>: " + passage
                + "<|im_end|>\n"
                + "<|im_start|>assistant\n<think>\n\n</think>\n\n";
    }

    /** P(yes) / (P(yes) + P(no)) from the first generated token; falls back to the generated text. */
    static double parse(JsonNode response) {
        double yes = 0;
        double no = 0;
        for (JsonNode candidate : response.path("logprobs").path(0).path("top_logprobs")) {
            String token = candidate.path("token").asText("").trim().toLowerCase(Locale.ROOT);
            double p = Math.exp(candidate.path("logprob").asDouble(Double.NEGATIVE_INFINITY));
            if (token.equals("yes")) {
                yes += p;
            } else if (token.equals("no")) {
                no += p;
            }
        }
        if (yes + no > 0) {
            return yes / (yes + no);
        }
        String text = response.path("response").asText("").trim().toLowerCase(Locale.ROOT);
        if (text.startsWith("yes")) {
            return 1;
        }
        if (text.startsWith("no")) {
            return 0;
        }
        throw new RagException("Unexpected output of the reranker model (expected yes or no): '" + cut(text) + "'");
    }

    private static String cut(String s) {
        return s == null ? "" : s.length() <= 200 ? s : s.substring(0, 200);
    }
}
