package edu.devcheck.contracts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContractSmokeTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static HttpServer server;

    @BeforeAll
    static void start() throws Exception {
        server = FixtureServer.start(0);
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Test
    void allOpenApiOperationsHaveExactlyOneReachableFixtureAndDeclaredStatuses() throws Exception {
        JsonNode openApi = resource("/openapi.json").path("paths");
        JsonNode fixtures = resource("/http-fixtures.json");
        Set<String> covered = new HashSet<>();
        for (JsonNode fixture : fixtures) {
            String path = fixture.path("path").asText();
            String method = fixture.path("method").asText();
            JsonNode operation = openApi.path(path).path(method.toLowerCase(java.util.Locale.ROOT));
            assertFalse(operation.isMissingNode(), () -> "Undeclared fixture: " + method + " " + path);
            assertTrue(covered.add(method + " " + path), "Duplicate fixture");
            String target = path.replaceAll("\\{[^}]+}", "demo");
            checkFixture(method, target, null, fixture.path("defaultResponse"), operation);
            var alternatives = fixture.path("scenarios").fields();
            while (alternatives.hasNext()) {
                var scenario = alternatives.next();
                checkFixture(method, target, scenario.getKey(), scenario.getValue(), operation);
            }
        }

        Set<String> declared = new HashSet<>();
        openApi.fields().forEachRemaining(path -> path.getValue().fieldNames().forEachRemaining(
                method -> declared.add(method.toUpperCase(java.util.Locale.ROOT) + " " + path.getKey())));
        assertEquals(declared, covered);
    }

    @Test
    void fixturesExposeReviewAndThreeDeterministicAcceptanceStates() throws Exception {
        JsonNode job = JSON.readTree(request("GET", "/api/jobs/job-draft-demo", null).body());
        assertEquals(DevCheckStates.DraftStatus.REVIEW_REQUIRED.name(), job.path("draft").path("status").asText());

        String report = "/api/projects/project-demo/acceptance-reports";
        assertEquals("VERIFIED", JSON.readTree(request("GET", report, null).body()).get(0).path("status").asText());
        assertEquals("FAILED", JSON.readTree(request("GET", report, "failed").body()).get(0).path("status").asText());
        assertEquals("NEEDS_EVIDENCE", JSON.readTree(request("GET", report, "missingEvidence").body())
                .get(0).path("status").asText());
    }

    @Test
    void rejectsUnknownRoutesAndScenarios() throws Exception {
        assertEquals(404, request("GET", "/api/not-a-route", null).statusCode());
        assertEquals(400, request("GET", "/api/health/live", "not-a-scenario").statusCode());
    }

    private static void checkFixture(String method, String path, String scenario,
                                     JsonNode expected, JsonNode operation) throws Exception {
        var actual = request(method, path, scenario);
        assertEquals(expected.path("status").asInt(), actual.statusCode(), method + " " + path);
        assertTrue(operation.path("responses").has(Integer.toString(actual.statusCode())));
        assertEquals("FIXTURE", actual.headers().firstValue("X-DevCheck-Mode").orElseThrow());
        assertEquals(expected.path("body"), JSON.readTree(actual.body()));
    }

    private static HttpResponse<String> request(String method, String path, String scenario) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path))
                    .method(method, HttpRequest.BodyPublishers.noBody());
            if (scenario != null) {
                request.header("X-DevCheck-Fixture", scenario);
            }
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode resource(String path) throws Exception {
        try (InputStream input = Objects.requireNonNull(ContractSmokeTest.class.getResourceAsStream(path))) {
            return JSON.readTree(input);
        }
    }
}
