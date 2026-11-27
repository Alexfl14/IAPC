package com.example.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Tiny JSON-over-HTTP client. It never throws: every failure comes back as {"error": "..."}. */
final class Api {

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private final String base;

    Api(String base) {
        this.base = base.replaceAll("/+$", "");
    }

    String base() {
        return base;
    }

    JsonNode get(String endpoint, int timeoutSeconds) {
        return send(HttpRequest.newBuilder(URI.create(base + endpoint)).GET(), timeoutSeconds);
    }

    /** POST with a JSON body; {@code body} may be a Map or a JsonNode. */
    JsonNode post(String endpoint, Object body, int timeoutSeconds) {
        try {
            String payload = json.writeValueAsString(body);
            return send(HttpRequest.newBuilder(URI.create(base + endpoint))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)), timeoutSeconds);
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    static boolean isError(JsonNode n) {
        return n != null && n.isObject() && n.has("error");
    }

    private JsonNode send(HttpRequest.Builder builder, int timeoutSeconds) {
        try {
            HttpRequest request = builder.header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(timeoutSeconds)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            String body = response.body() == null ? "" : response.body();
            JsonNode node;
            try {
                node = json.readTree(body);
            } catch (Exception notJson) {
                node = null;
            }
            if (node == null || node.isMissingNode() || node.isNull()) {
                return response.statusCode() >= 400
                        ? error("HTTP " + response.statusCode()).put("details", body)
                        : json.createObjectNode();
            }
            if (response.statusCode() >= 400 && node.isObject() && !node.has("error")) {
                ((ObjectNode) node).put("error", "HTTP " + response.statusCode());
            }
            return node;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return error("interrupted");
        } catch (Exception e) {
            return error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private ObjectNode error(String message) {
        return json.createObjectNode().put("error", message);
    }
}
