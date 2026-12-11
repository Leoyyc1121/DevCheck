package edu.devcheck.it.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Real HTTP client for WildFly REST integration tests with built-in OpenAPI wire validation
 * and anti-fixture assertions.
 */
public final class ItHttpClient implements AutoCloseable {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final String baseUrl;
    private final HttpClient client;
    private final OpenApiContractValidator validator;

    public ItHttpClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        this.validator = new OpenApiContractValidator();
    }

    public ObjectMapper mapper() {
        return JSON;
    }

    public OpenApiContractValidator validator() {
        return validator;
    }

    public JsonNode get(String pathAndQuery, String openApiTemplate, int expectedStatus) {
        HttpResponse<String> resp = sendRaw("GET", pathAndQuery, null, Map.of());
        return assertAndValidate("GET", pathAndQuery, openApiTemplate, expectedStatus, resp);
    }

    public JsonNode postJson(String pathAndQuery, String openApiTemplate, Object body, int expectedStatus) {
        return postJson(pathAndQuery, openApiTemplate, body, Map.of(), expectedStatus);
    }

    public JsonNode postJson(String pathAndQuery, String openApiTemplate, Object body,
                             Map<String, String> headers, int expectedStatus) {
        try {
            String raw = JSON.writeValueAsString(body);
            return postRaw(pathAndQuery, openApiTemplate, raw, headers, expectedStatus);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize request payload", e);
        }
    }

    public JsonNode postRaw(String pathAndQuery, String openApiTemplate, String rawJson,
                            Map<String, String> headers, int expectedStatus) {
        HttpResponse<String> resp = sendRaw("POST", pathAndQuery, rawJson, headers);
        return assertAndValidate("POST", pathAndQuery, openApiTemplate, expectedStatus, resp);
    }

    public HttpResponse<String> sendRaw(String method, String pathAndQuery, String rawBody,
                                        Map<String, String> headers) {
        URI uri = URI.create(baseUrl + pathAndQuery);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json");
        if (rawBody != null) {
            builder.header("Content-Type", "application/json; charset=utf-8");
            builder.method(method, HttpRequest.BodyPublishers.ofString(rawBody));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            builder.header(entry.getKey(), entry.getValue());
        }
        try {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("HTTP request failed: " + method + " " + uri, e);
        }
    }

    public JsonNode pollJobUntilTerminal(String jobId, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        JsonNode last = null;
        while (Instant.now().isBefore(deadline)) {
            last = get("/api/jobs/" + jobId, "/api/jobs/{jobId}", 200);
            String status = last.path("status").asText();
            if ("SUCCEEDED".equals(status) || "FAILED".equals(status) || "TIMEOUT".equals(status)) {
                return last;
            }
            assertTrue("QUEUED".equals(status) || "RUNNING".equals(status),
                    () -> "Unexpected intermediate job status: " + status);
            try {
                Thread.sleep(60);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while polling job " + jobId, e);
            }
        }
        fail("Job " + jobId + " did not reach terminal status within " + timeout + "; last=" + last);
        return null;
    }

    private JsonNode assertAndValidate(String method, String pathAndQuery, String openApiTemplate,
                                       int expectedStatus, HttpResponse<String> response) {
        Optional<String> modeHeader = response.headers().firstValue("X-DevCheck-Mode");
        modeHeader.ifPresent(val -> assertNotEquals("FIXTURE", val,
                "Production/integration server must NEVER emit X-DevCheck-Mode: FIXTURE"));

        assertEquals(expectedStatus, response.statusCode(),
                () -> "Unexpected HTTP status for " + method + " " + pathAndQuery
                        + "; body=" + response.body());

        Optional<String> contentType = response.headers().firstValue("Content-Type");
        assertTrue(contentType.isPresent() && contentType.get().toLowerCase().contains("application/json"),
                () -> "Expected application/json Content-Type for " + method + " " + pathAndQuery
                        + ", got " + contentType.orElse("<missing>"));

        return validator.validateResponse(method, openApiTemplate, response.statusCode(), response.body());
    }

    @Override
    public void close() {
        client.close();
    }
}
