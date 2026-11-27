package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.exception.RagException;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Downloads content from the internet. Kept separate so tests can replace it. */
@Component
public class HttpFetcher {
    private static final int MAX_BYTES = 30 * 1024 * 1024;

    private final HttpClient client;
    private final Duration timeout;
    private final String userAgent;

    public HttpFetcher(RagConfigData config) {
        this.timeout = Duration.ofSeconds(config.getInternet().getTimeoutSeconds());
        this.userAgent = config.getInternet().getUserAgent();
        this.client = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public byte[] getBytes(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("User-Agent", userAgent)
                    .header("Accept", "*/*")
                    .GET()
                    .build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() / 100 != 2) {
                throw new RagException("HTTP " + response.statusCode() + " for " + url);
            }
            if (response.body().length > MAX_BYTES) {
                throw new RagException("Response too large (" + response.body().length + " bytes) for " + url);
            }
            return response.body();
        } catch (IllegalArgumentException e) {
            throw new RagException("Invalid URL: " + url, e);
        } catch (IOException e) {
            throw new RagException("Could not fetch " + url + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RagException("Fetch interrupted for " + url, e);
        }
    }

    public String getString(String url) {
        return new String(getBytes(url), StandardCharsets.UTF_8);
    }
}
