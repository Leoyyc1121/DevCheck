package edu.devcheck.contracts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangeContract03Test {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern SENSITIVE_LEAK_PATTERN = Pattern.compile(
            "(?i)(Bearer\\s+[A-Za-z0-9._-]+|sk-[A-Za-z0-9_-]{12,}|password\\s*=|-----BEGIN [^\\n]*PRIVATE KEY)");

    private static JsonNode openApi;
    private static JsonNode schemas;
    private static HttpServer server;

    @BeforeAll
    static void setUp() throws Exception {
        openApi = readResource("/openapi.json");
        schemas = openApi.path("components").path("schemas");
        server = FixtureServer.start(0);
    }

    @AfterAll
    static void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void openApiVersion03AndEnumsAlignWithDevCheckStates() {
        assertEquals("3.0.3", openApi.path("openapi").asText());
        assertEquals("0.3.0", openApi.path("info").path("version").asText());

        for (var entry : schemas.properties()) {
            String schemaName = entry.getKey();
            JsonNode schema = entry.getValue();
            if ("object".equals(schema.path("type").asText())) {
                assertTrue(schema.has("additionalProperties") && !schema.get("additionalProperties").asBoolean(true),
                        () -> schemaName + " must enforce additionalProperties: false");
            }
        }

        assertEquals(enumNames(DevCheckStates.SourceSide.class),
                schemaEnumValues(schemas.path("SourceChunk").path("properties").path("side")));
        assertEquals(enumNames(DevCheckStates.ChangeType.class),
                schemaEnumValues(schemas.path("StoredChangeFact").path("properties").path("type")));
        assertEquals(enumNames(DevCheckStates.ChangeLayer.class),
                schemaEnumValues(schemas.path("StoredChangeFact").path("properties").path("layers").path("items")));
        assertEquals(enumNames(DevCheckStates.SkipReason.class),
                schemaEnumValues(schemas.path("StoredChangeFact").path("properties").path("skipReason")));
        assertEquals(enumNames(DevCheckStates.SuggestionStatus.class),
                schemaEnumValues(schemas.path("ChangeReport").path("properties").path("suggestionStatus")));

        // Preserve exact 0.2 required field sets for full backward compatibility
        assertEquals(Set.of("sourceId", "path", "startLine", "text"),
                requiredFields("SourceChunk"));
        assertEquals(Set.of("changeId", "path", "type", "layers", "sourceRefs"),
                requiredFields("StoredChangeFact"));
        assertEquals("#/components/schemas/StoredChangeFact",
                schemas.path("ChangeFact").path("allOf").path(0).path("$ref").asText());
        assertEquals(Set.of("impactId", "path", "reason", "sourceRefs"),
                requiredFields("Impact"));
        assertEquals(Set.of("baselineCommitSha", "workingTreeSnapshotId", "idempotencyKey",
                "changes", "impacts", "sources"), requiredFields("ChangeJob"));
        assertEquals(Set.of("text", "sourceRefs"),
                requiredFields("Suggestion"));
        assertEquals(Set.of("reportId", "baselineCommitSha", "workingTreeSnapshotId",
                "changes", "impacts", "suggestedChecks"), requiredFields("ChangeReport"));
        assertEquals(Set.of("acId", "revision"),
                requiredFields("CriterionRef"));
    }

    @Test
    void allOpenApiExamplesAndHttpFixturesValidateAgainstOpenApi03Schemas() throws Exception {
        JsonNode paths = openApi.path("paths");
        for (var pathEntry : paths.properties()) {
            String routePath = pathEntry.getKey();
            for (var opEntry : pathEntry.getValue().properties()) {
                String method = opEntry.getKey().toUpperCase(Locale.ROOT);
                JsonNode op = opEntry.getValue();
                JsonNode reqContent = op.path("requestBody").path("content").path("application/json");
                if (reqContent.has("example")) {
                    validateAgainstSchema(reqContent.get("example"), reqContent.get("schema"),
                            method + " " + routePath + " requestBody.example");
                }
                for (var respEntry : op.path("responses").properties()) {
                    String status = respEntry.getKey();
                    JsonNode respContent = respEntry.getValue().path("content").path("application/json");
                    if (respContent.has("example")) {
                        validateAgainstSchema(respContent.get("example"), respContent.get("schema"),
                                method + " " + routePath + " response[" + status + "].example");
                    }
                }
            }
        }

        JsonNode changeJobExample = paths.path("/api/projects/{projectId}/change-jobs")
                .path("post").path("requestBody").path("content").path("application/json").path("example");
        validateChangeJobIntegrity(changeJobExample);

        JsonNode fixtures = readResource("/http-fixtures.json");
        for (JsonNode fixture : fixtures) {
            String routePath = fixture.path("path").asText();
            String method = fixture.path("method").asText();
            JsonNode op = paths.path(routePath).path(method.toLowerCase(Locale.ROOT));
            validateFixtureResponseSchema(method, routePath, "default", fixture.path("defaultResponse"), op);
            for (Map.Entry<String, JsonNode> sc : fixture.path("scenarios").properties()) {
                validateFixtureResponseSchema(method, routePath, sc.getKey(), sc.getValue(), op);
            }
        }
    }

    @Test
    void archivedGitRequestsAndHttpJobAndHistoryAgree() throws Exception {
        for (String scenario : List.of("gitSuccess", "gitEmpty", "gitDegraded", "gitLegacy")) {
            var expected = readResource(scenario.equals("gitEmpty")
                    ? "/git/empty-change-job-request.json" : "/git/change-job-request.json");
            var report = getJson("/api/projects/project-demo/change-reports", scenario).get(0);
            var job = getJson("/api/jobs/job-" + scenario, scenario);
            validateNamedSchema(job, "Job");
            validateChangeReportIntegrity(report);
            assertEquals(report, job.path("changeReport"));
            assertEquals("SUCCEEDED", job.path("status").asText());
            for (String field : List.of("baselineCommitSha", "workingTreeSnapshotId", "changes", "impacts")) {
                assertEquals(expected.path(field), report.path(field), scenario + " " + field);
            }
            if (scenario.equals("gitLegacy")) {
                assertFalse(report.has("sources") || report.has("criteria") || report.has("suggestionStatus"));
                continue;
            }
            assertEquals(expected.path("sources"), report.path("sources"));
            assertEquals(expected.path("criteria"), report.path("criteria"));
            assertEquals(switch (scenario) {
                case "gitEmpty" -> "NOT_REQUESTED";
                case "gitDegraded" -> "UNAVAILABLE";
                default -> "AVAILABLE";
            }, report.path("suggestionStatus").asText());
            assertEquals(scenario.equals("gitSuccess") ? 1 : 0, report.path("suggestedChecks").size());
        }
    }

    @Test
    void fixtureServerReplaysSuccessEmptyDegradedAndLegacyChangeScenariosEndToEnd() throws Exception {
        // 1. POST /change-jobs scenarios
        HttpResponse<String> postQueued = request("POST", "/api/projects/project-demo/change-jobs", null);
        assertEquals(202, postQueued.statusCode());
        assertEquals("CHANGE", JSON.readTree(postQueued.body()).path("kind").asText());
        assertEquals(400, request("POST", "/api/projects/project-demo/change-jobs", "invalid").statusCode());
        assertEquals(409, request("POST", "/api/projects/project-demo/change-jobs", "conflict").statusCode());
        assertEquals(503, request("POST", "/api/projects/project-demo/change-jobs", "unavailable").statusCode());

        // 2. Success (AVAILABLE) scenario via GET /change-reports and GET /jobs/{jobId}
        JsonNode defaultReports = getJson("/api/projects/project-demo/change-reports", null);
        JsonNode successReports = getJson("/api/projects/project-demo/change-reports", "success");
        JsonNode jobChange = getJson("/api/jobs/job-change-demo", "change").path("changeReport");
        JsonNode jobChangeSuccess = getJson("/api/jobs/job-change-demo", "changeSuccess").path("changeReport");
        assertEquals(defaultReports, successReports);
        assertEquals(successReports.get(0), jobChange);
        assertEquals(jobChange, jobChangeSuccess);

        JsonNode available = successReports.get(0);
        assertEquals("AVAILABLE", available.path("suggestionStatus").asText());
        validateChangeReportIntegrity(available);

        Set<String> observedSides = new HashSet<>();
        for (JsonNode src : available.path("sources")) {
            observedSides.add(src.path("side").asText());
            assertFalse(src.path("path").asText().contains(".env"), "Sensitive .env must never enter wire sources");
        }
        assertEquals(Set.of("BASELINE", "WORKTREE"), observedSides);

        Set<String> observedTypes = new HashSet<>();
        Set<String> observedLayers = new HashSet<>();
        for (JsonNode chg : available.path("changes")) {
            String type = chg.path("type").asText();
            observedTypes.add(type);
            chg.path("layers").forEach(l -> observedLayers.add(l.asText()));
            if ("SKIPPED".equals(type)) {
                assertEquals("BINARY", chg.path("skipReason").asText());
                assertEquals(0, chg.path("sourceRefs").size());
            } else {
                assertFalse(chg.has("skipReason"));
            }
            if ("RENAMED".equals(type)) {
                assertEquals("src/main/java/demo/ReceiptNote.java", chg.path("oldPath").asText());
            }
            if ("NO_NET_CHANGE".equals(type)) {
                assertEquals(List.of("COMMITTED", "UNSTAGED"), toStringList(chg.path("layers")));
            }
        }
        assertEquals(Set.of("MODIFIED", "DELETED", "RENAMED", "ADDED", "NO_NET_CHANGE", "SKIPPED"), observedTypes);
        assertEquals(Set.of("COMMITTED", "STAGED", "UNSTAGED", "UNTRACKED"), observedLayers);

        // Verify config edit (change-4) has zero fake Java impact edges, and empty possibleImpactIds: [] is valid
        for (JsonNode imp : available.path("impacts")) {
            assertFalse(toStringList(imp.path("changeIds")).contains("change-4"),
                    "Config edit must not fabricate fake Java impact edges");
            assertFalse(toStringList(imp.path("changeIds")).contains("change-5"),
                    "NO_NET_CHANGE must not trigger impact edges");
        }
        assertEquals(List.of("impact-1"), toStringList(available.path("suggestedChecks").get(0).path("possibleImpactIds")));
        assertEquals(List.of(), toStringList(available.path("suggestedChecks").get(1).path("possibleImpactIds")));

        // 3. Empty diff (NOT_REQUESTED) scenario
        JsonNode emptyReport = getJson("/api/projects/project-demo/change-reports", "empty").get(0);
        JsonNode jobEmpty = getJson("/api/jobs/job-change-demo", "changeEmpty").path("changeReport");
        assertEquals(emptyReport, jobEmpty);
        assertEquals("NOT_REQUESTED", emptyReport.path("suggestionStatus").asText());
        assertTrue(emptyReport.path("suggestionReason").asText().length() > 0);
        assertEquals(0, emptyReport.path("changes").size());
        assertEquals(0, emptyReport.path("impacts").size());
        assertEquals(0, emptyReport.path("suggestedChecks").size());
        validateChangeReportIntegrity(emptyReport);

        // 4. Degraded model (UNAVAILABLE) scenario preserves facts + sanitized reason + empty suggestions
        JsonNode degradedReport = getJson("/api/projects/project-demo/change-reports", "degraded").get(0);
        JsonNode jobDegraded = getJson("/api/jobs/job-change-demo", "changeDegraded").path("changeReport");
        assertEquals(degradedReport, jobDegraded);
        assertEquals("UNAVAILABLE", degradedReport.path("suggestionStatus").asText());
        assertEquals(available.path("changes"), degradedReport.path("changes"),
                "Degraded report must preserve original Git diff facts");
        assertEquals(available.path("impacts"), degradedReport.path("impacts"),
                "Degraded report must preserve original 1-hop impact facts");
        assertEquals(0, degradedReport.path("suggestedChecks").size());
        String degradedReason = degradedReport.path("suggestionReason").asText();
        assertFalse(degradedReason.isBlank());
        assertFalse(SENSITIVE_LEAK_PATTERN.matcher(degradedReason).find(),
                "Degraded suggestionReason must be sanitized");
        validateChangeReportIntegrity(degradedReport);

        // 5. Legacy 0.2 history scenario (missing side / changeIds / suggestionStatus / sources)
        JsonNode legacyReports = getJson("/api/projects/project-demo/change-reports", "legacy");
        assertEquals(2, legacyReports.size());
        JsonNode legacyNoSources = legacyReports.get(0);
        JsonNode jobLegacy = getJson("/api/jobs/job-change-demo", "changeLegacy").path("changeReport");
        assertEquals(legacyNoSources, jobLegacy);
        assertFalse(legacyNoSources.has("suggestionStatus"));
        assertFalse(legacyNoSources.has("sources"));
        assertFalse(legacyNoSources.path("impacts").get(0).has("changeIds"));
        assertFalse(legacyNoSources.path("suggestedChecks").get(0).has("changeIds"));
        assertEquals(SourceResolution.UNLOCATABLE,
                resolveReportSource(legacyNoSources, "src-legacy-unarchived-1"),
                "Legacy 0.2 report without archived sources must mark missing sourceRefs as UNLOCATABLE");

        JsonNode legacySidelessArchived = legacyReports.get(1);
        assertFalse(legacySidelessArchived.has("suggestionStatus"));
        assertTrue(legacySidelessArchived.has("sources"));
        assertFalse(legacySidelessArchived.path("sources").get(0).has("side"));
        assertEquals(SourceResolution.LOCATED_SIDE_UNSPECIFIED,
                resolveReportSource(legacySidelessArchived, "src-price-1"),
                "Legacy 0.2 archived chunk without side must not guess BASELINE or WORKTREE");

        // 6. Queued and Timeout CHANGE job scenarios
        assertEquals("QUEUED", getJson("/api/jobs/job-change-demo", "changeQueued").path("status").asText());
        JsonNode timeoutJob = getJson("/api/jobs/job-change-demo", "changeTimeout");
        assertEquals("TIMEOUT", timeoutJob.path("status").asText());
        assertEquals("MODEL_TIMEOUT", timeoutJob.path("error").path("code").asText());
    }

    @Test
    void preservesBackwardCompatibilityForMinimal02Payloads() throws Exception {
        JsonNode legacy02Job = JSON.readTree("""
                {
                  "baselineCommitSha": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "workingTreeSnapshotId": "tree-02",
                  "idempotencyKey": "idem-02",
                  "changes": [{
                    "changeId": "c-1",
                    "path": "src/main/java/demo/Price.java",
                    "type": "MODIFIED",
                    "layers": ["UNSTAGED"],
                    "sourceRefs": ["s-1"]
                  }],
                  "impacts": [{
                    "impactId": "i-1",
                    "path": "src/main/java/demo/Order.java",
                    "reason": "Imports Price",
                    "sourceRefs": ["s-1"]
                  }],
                  "sources": [{
                    "sourceId": "s-1",
                    "path": "src/main/java/demo/Price.java",
                    "startLine": 1,
                    "text": "package demo;"
                  }]
                }
                """);
        assertDoesNotThrow(() -> validateNamedSchema(legacy02Job, "ChangeJob"));
        assertDoesNotThrow(() -> validateChangeJobIntegrity(legacy02Job));

        JsonNode legacy02Report = JSON.readTree("""
                {
                  "reportId": "rep-02",
                  "baselineCommitSha": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "workingTreeSnapshotId": "tree-02",
                  "changes": [{
                    "changeId": "c-1",
                    "path": "src/main/java/demo/Price.java",
                    "type": "MODIFIED",
                    "layers": ["UNSTAGED"],
                    "sourceRefs": ["s-1"]
                  }],
                  "impacts": [{
                    "impactId": "i-1",
                    "path": "src/main/java/demo/Order.java",
                    "reason": "Imports Price",
                    "sourceRefs": ["s-1"]
                  }],
                  "suggestedChecks": [{
                    "text": "Run PriceTest",
                    "sourceRefs": ["s-1"]
                  }]
                }
                """);
        assertDoesNotThrow(() -> validateNamedSchema(legacy02Report, "ChangeReport"));
        assertDoesNotThrow(() -> validateChangeReportIntegrity(legacy02Report));

        JsonNode snapshot02 = JSON.readTree("""
                {
                  "manifest": [{
                    "path": "src/main/java/demo/Price.java",
                    "sha256": "151a456108fa94e3fd8c918d91a0556ee8177d351691a63ce3265c19f2791a30"
                  }],
                  "chunks": [{
                    "sourceId": "s-1",
                    "path": "src/main/java/demo/Price.java",
                    "startLine": 1,
                    "text": "package demo;"
                  }]
                }
                """);
        assertDoesNotThrow(() -> validateNamedSchema(snapshot02, "SnapshotInput"));
    }

    @Test
    void historicalSkippedFactsRemainReadableWithoutWeakeningNewPayloads() throws Exception {
        ObjectNode legacy = (ObjectNode) JSON.readTree("""
                {
                  "baselineCommitSha": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "workingTreeSnapshotId": "tree-02",
                  "idempotencyKey": "legacy-skipped",
                  "changes": [{
                    "changeId": "c-skip", "path": "icon.bin", "type": "SKIPPED",
                    "layers": ["UNTRACKED"], "sourceRefs": []
                  }],
                  "impacts": [], "sources": []
                }
                """);
        validateNamedSchema(legacy, "ChangeJob");
        validateChangeJobIntegrity(legacy);
        ObjectNode history = legacy.deepCopy();
        history.remove(List.of("idempotencyKey", "sources"));
        history.put("reportId", "old-report");
        history.putArray("suggestedChecks");
        validateNamedSchema(history, "ChangeReport");
        validateChangeReportIntegrity(history);

        history.put("suggestionStatus", "NOT_REQUESTED");
        assertThrows(ContractValidationException.class, () -> validateNamedSchema(history, "ChangeReport"));
        legacy.withArray("sources").addObject().put("sourceId", "src").put("path", "A.java")
                .put("startLine", 1).put("text", "class A {}").put("side", "WORKTREE");
        assertThrows(ContractValidationException.class, () -> validateNamedSchema(legacy, "ChangeJob"));
        for (ObjectNode body : List.of(legacy, history)) {
            ((ObjectNode) body.path("changes").get(0)).put("skipReason", "BINARY");
        }
        validateNamedSchema(legacy, "ChangeJob");
        validateNamedSchema(history, "ChangeReport");
    }

    @Test
    void enforcesSkippedRequiresSkipReasonAndRejectsInvalidSchemaPayloads() throws Exception {
        for (DevCheckStates.SkipReason reason : DevCheckStates.SkipReason.values()) {
            ObjectNode validSkipped = JSON.createObjectNode()
                    .put("changeId", "c-skip-" + reason.name())
                    .put("path", "assets/item.dat")
                    .put("type", "SKIPPED")
                    .put("skipReason", reason.name());
            validSkipped.putArray("layers").add("UNTRACKED");
            validSkipped.putArray("sourceRefs");
            assertDoesNotThrow(() -> validateNamedSchema(validSkipped, "ChangeFact"));
        }

        // 1. type == SKIPPED without skipReason -> REJECTED
        JsonNode skippedMissingReason = JSON.readTree("""
                {
                  "changeId": "c-bad-skip",
                  "path": "assets/logo.bin",
                  "type": "SKIPPED",
                  "layers": ["UNTRACKED"],
                  "sourceRefs": []
                }
                """);
        assertThrows(ContractValidationException.class,
                () -> validateNamedSchema(skippedMissingReason, "ChangeFact"));

        // 2. type == SKIPPED with invalid skipReason enum -> REJECTED
        JsonNode skippedUnknownReason = JSON.readTree("""
                {
                  "changeId": "c-bad-enum",
                  "path": "assets/logo.bin",
                  "type": "SKIPPED",
                  "skipReason": "SECRET_ENV",
                  "layers": ["UNTRACKED"],
                  "sourceRefs": []
                }
                """);
        assertThrows(ContractValidationException.class,
                () -> validateNamedSchema(skippedUnknownReason, "ChangeFact"));

        // 3. Non-SKIPPED types carrying skipReason -> REJECTED
        for (String nonSkippedType : List.of("ADDED", "MODIFIED", "DELETED", "RENAMED", "NO_NET_CHANGE")) {
            ObjectNode nonSkippedWithReason = JSON.createObjectNode()
                    .put("changeId", "c-bad-" + nonSkippedType)
                    .put("path", "src/main/java/demo/A.java")
                    .put("type", nonSkippedType)
                    .put("skipReason", "BINARY");
            nonSkippedWithReason.putArray("layers").add("UNSTAGED");
            nonSkippedWithReason.putArray("sourceRefs");
            assertThrows(ContractValidationException.class,
                    () -> validateNamedSchema(nonSkippedWithReason, "ChangeFact"),
                    "Non-SKIPPED type " + nonSkippedType + " must reject skipReason");
        }

        // 4. Impact with empty changeIds: [] -> REJECTED (minItems: 1)
        JsonNode emptyImpactChangeIds = JSON.readTree("""
                {
                  "impactId": "i-1",
                  "path": "src/main/java/demo/Order.java",
                  "reason": "Imports Price",
                  "changeIds": [],
                  "sourceRefs": ["s-1"]
                }
                """);
        assertThrows(ContractValidationException.class,
                () -> validateNamedSchema(emptyImpactChangeIds, "Impact"));

        // 5. Suggestion with empty changeIds: [] -> REJECTED, while empty possibleImpactIds: [] -> ACCEPTED
        JsonNode emptySuggestionChangeIds = JSON.readTree("""
                {
                  "text": "Run PriceTest",
                  "reason": "Direct edit",
                  "changeIds": [],
                  "possibleImpactIds": [],
                  "sourceRefs": ["s-1"]
                }
                """);
        assertThrows(ContractValidationException.class,
                () -> validateNamedSchema(emptySuggestionChangeIds, "Suggestion"));

        JsonNode emptyPossibleImpactsAllowed = JSON.readTree("""
                {
                  "text": "Check config key",
                  "reason": "Config edit without Java callers",
                  "changeIds": ["c-1"],
                  "possibleImpactIds": [],
                  "sourceRefs": ["s-1"]
                }
                """);
        assertDoesNotThrow(() -> validateNamedSchema(emptyPossibleImpactsAllowed, "Suggestion"));

        // 6. CriterionRef with revision 0 -> REJECTED (minimum: 1)
        JsonNode invalidCriterionRef = JSON.readTree("""
                {"acId": "AC-1", "revision": 0}
                """);
        assertThrows(ContractValidationException.class,
                () -> validateNamedSchema(invalidCriterionRef, "CriterionRef"));

        // 7. additionalProperties: false across 0.3 schemas
        ObjectNode extraOnChunk = (ObjectNode) JSON.readTree("""
                {"sourceId":"s-1","path":"pom.xml","startLine":1,"text":"<project/>","side":"WORKTREE","unexpected":1}
                """);
        assertThrows(ContractValidationException.class, () -> validateNamedSchema(extraOnChunk, "SourceChunk"));
    }

    @Test
    void enforcesEndToEndReferenceIntegrityAndRejectsOutOfBoundsCitations() throws Exception {
        JsonNode validReport = getJson("/api/projects/project-demo/change-reports", "success").get(0);
        assertDoesNotThrow(() -> validateChangeReportIntegrity(validReport));

        // Negative 1: ChangeFact cites unknown sourceRef
        ObjectNode unknownChangeSource = validReport.deepCopy();
        ((ArrayNode) unknownChangeSource.path("changes").get(0).path("sourceRefs")).add("src-not-submitted");
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(unknownChangeSource));

        // Negative 2: Impact cites unknown sourceRef
        ObjectNode unknownImpactSource = validReport.deepCopy();
        ((ArrayNode) unknownImpactSource.path("impacts").get(0).path("sourceRefs")).add("src-unknown-99");
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(unknownImpactSource));

        // Negative 3: Impact cites unknown changeId
        ObjectNode unknownImpactChangeId = validReport.deepCopy();
        ((ArrayNode) unknownImpactChangeId.path("impacts").get(0).path("changeIds")).add("change-999");
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(unknownImpactChangeId));

        // Negative 4: Impact cites NO_NET_CHANGE or SKIPPED changeId
        ObjectNode impactCitesNoNetChange = validReport.deepCopy();
        ArrayNode impChanges = (ArrayNode) impactCitesNoNetChange.path("impacts").get(0).path("changeIds");
        impChanges.removeAll();
        impChanges.add("change-5"); // change-5 is NO_NET_CHANGE
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(impactCitesNoNetChange));

        ObjectNode impactCitesSkipped = validReport.deepCopy();
        ArrayNode impSkipped = (ArrayNode) impactCitesSkipped.path("impacts").get(0).path("changeIds");
        impSkipped.removeAll();
        impSkipped.add("change-6"); // change-6 is SKIPPED
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(impactCitesSkipped));

        // Negative 5: Suggestion cites unknown sourceRef
        ObjectNode unknownSuggestionSource = validReport.deepCopy();
        ((ArrayNode) unknownSuggestionSource.path("suggestedChecks").get(0).path("sourceRefs")).add("src-cross-req");
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(unknownSuggestionSource));

        // Negative 6: Suggestion cites unknown changeId
        ObjectNode unknownSuggestionChange = validReport.deepCopy();
        ((ArrayNode) unknownSuggestionChange.path("suggestedChecks").get(0).path("changeIds")).add("change-other");
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(unknownSuggestionChange));

        // Negative 7: Suggestion cites unknown possibleImpactId
        ObjectNode unknownSuggestionImpact = validReport.deepCopy();
        ((ArrayNode) unknownSuggestionImpact.path("suggestedChecks").get(0).path("possibleImpactIds")).add("impact-999");
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(unknownSuggestionImpact));

        // Negative 8: DELETED change cites WORKTREE side instead of BASELINE
        ObjectNode deletedCitesWorktree = validReport.deepCopy();
        ArrayNode delRefs = (ArrayNode) deletedCitesWorktree.path("changes").get(1).path("sourceRefs");
        delRefs.removeAll();
        delRefs.add("src-price-work"); // side == WORKTREE
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(deletedCitesWorktree));

        // Negative 9: ADDED change cites BASELINE side instead of WORKTREE
        ObjectNode addedCitesBaseline = validReport.deepCopy();
        ArrayNode addRefs = (ArrayNode) addedCitesBaseline.path("changes").get(3).path("sourceRefs");
        addRefs.removeAll();
        addRefs.add("src-price-base"); // side == BASELINE
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(addedCitesBaseline));

        // Negative 10: RENAMED change missing oldPath
        ObjectNode renamedMissingOldPath = validReport.deepCopy();
        ((ObjectNode) renamedMissingOldPath.path("changes").get(2)).remove("oldPath");
        assertThrows(ContractValidationException.class, () -> validateChangeReportIntegrity(renamedMissingOldPath));

        // Negative 11: suggestionStatus UNAVAILABLE or NOT_REQUESTED with non-empty suggestedChecks
        ObjectNode degradedWithFakeSuggestions = validReport.deepCopy();
        degradedWithFakeSuggestions.put("suggestionStatus", "UNAVAILABLE");
        degradedWithFakeSuggestions.put("suggestionReason", "MODEL_TIMEOUT");
        assertThrows(ContractValidationException.class,
                () -> validateChangeReportIntegrity(degradedWithFakeSuggestions));

        // Negative 12: Duplicate sourceId in ChangeJob
        JsonNode validJob = openApi.path("paths").path("/api/projects/{projectId}/change-jobs")
                .path("post").path("requestBody").path("content").path("application/json").path("example");
        ObjectNode duplicateSourceJob = validJob.deepCopy();
        ((ArrayNode) duplicateSourceJob.path("sources")).add(validJob.path("sources").get(0).deepCopy());
        assertThrows(ContractValidationException.class, () -> validateChangeJobIntegrity(duplicateSourceJob));
    }

    private enum SourceResolution {
        LOCATED_BASELINE,
        LOCATED_WORKTREE,
        LOCATED_SIDE_UNSPECIFIED,
        UNLOCATABLE
    }

    private static SourceResolution resolveReportSource(JsonNode report, String sourceRef) {
        JsonNode sources = report.path("sources");
        if (!sources.isArray()) {
            return SourceResolution.UNLOCATABLE;
        }
        for (JsonNode chunk : sources) {
            if (sourceRef.equals(chunk.path("sourceId").asText())) {
                if (!chunk.has("side") || chunk.get("side").isNull()) {
                    return SourceResolution.LOCATED_SIDE_UNSPECIFIED;
                }
                return "BASELINE".equals(chunk.get("side").asText())
                        ? SourceResolution.LOCATED_BASELINE
                        : SourceResolution.LOCATED_WORKTREE;
            }
        }
        return SourceResolution.UNLOCATABLE;
    }

    static void validateChangeJobIntegrity(JsonNode job) {
        validateNamedSchema(job, "ChangeJob");
        validateFactsAndSourcesIntegrity(job.path("changes"), job.path("impacts"), job.path("sources"), true);
    }

    static void validateChangeReportIntegrity(JsonNode report) {
        validateNamedSchema(report, "ChangeReport");
        boolean hasArchivedSources = report.has("sources") && report.get("sources").isArray();
        Map<String, JsonNode> sourcesById = validateFactsAndSourcesIntegrity(
                report.path("changes"),
                report.path("impacts"),
                report.path("sources"),
                hasArchivedSources);

        Set<String> changeIds = new HashSet<>();
        for (JsonNode chg : report.path("changes")) {
            changeIds.add(chg.path("changeId").asText());
        }
        Set<String> impactIds = new HashSet<>();
        for (JsonNode imp : report.path("impacts")) {
            impactIds.add(imp.path("impactId").asText());
        }

        if (report.has("suggestionStatus")) {
            String status = report.get("suggestionStatus").asText();
            int checkCount = report.path("suggestedChecks").size();
            if (("NOT_REQUESTED".equals(status) || "UNAVAILABLE".equals(status)) && checkCount > 0) {
                throw new ContractValidationException(
                        "ChangeReport with suggestionStatus=" + status + " must have empty suggestedChecks");
            }
            if ("UNAVAILABLE".equals(status)
                    && (!report.has("suggestionReason") || report.get("suggestionReason").asText().isBlank())) {
                throw new ContractValidationException(
                        "ChangeReport with suggestionStatus=UNAVAILABLE must provide suggestionReason");
            }
        }

        for (int i = 0; i < report.path("suggestedChecks").size(); i++) {
            JsonNode suggestion = report.path("suggestedChecks").get(i);
            String path = "$.suggestedChecks[" + i + "]";
            if (hasArchivedSources) {
                for (JsonNode ref : suggestion.path("sourceRefs")) {
                    if (!sourcesById.containsKey(ref.asText())) {
                        throw new ContractValidationException(
                                path + ".sourceRefs cites unknown/unsubmitted sourceId '" + ref.asText() + "'");
                    }
                }
            }
            if (suggestion.has("changeIds")) {
                for (JsonNode cid : suggestion.get("changeIds")) {
                    if (!changeIds.contains(cid.asText())) {
                        throw new ContractValidationException(
                                path + ".changeIds cites unknown changeId '" + cid.asText() + "'");
                    }
                }
            }
            if (suggestion.has("possibleImpactIds")) {
                for (JsonNode iid : suggestion.get("possibleImpactIds")) {
                    if (!impactIds.contains(iid.asText())) {
                        throw new ContractValidationException(
                                path + ".possibleImpactIds cites unknown impactId '" + iid.asText() + "'");
                    }
                }
            }
        }
    }

    private static Map<String, JsonNode> validateFactsAndSourcesIntegrity(
            JsonNode changes, JsonNode impacts, JsonNode sources, boolean hasSources) {
        Map<String, JsonNode> sourcesById = new HashMap<>();
        if (hasSources) {
            for (int i = 0; i < sources.size(); i++) {
                JsonNode src = sources.get(i);
                String sid = src.path("sourceId").asText();
                if (sourcesById.put(sid, src) != null) {
                    throw new ContractValidationException("Duplicate sourceId '" + sid + "' at $.sources[" + i + "]");
                }
            }
        }

        Map<String, String> changeTypesById = new HashMap<>();
        for (int i = 0; i < changes.size(); i++) {
            JsonNode chg = changes.get(i);
            String path = "$.changes[" + i + "]";
            String cid = chg.path("changeId").asText();
            String type = chg.path("type").asText();
            if (changeTypesById.put(cid, type) != null) {
                throw new ContractValidationException("Duplicate changeId '" + cid + "' at " + path);
            }
            if ("RENAMED".equals(type) && (!chg.has("oldPath") || chg.get("oldPath").asText().isBlank())) {
                throw new ContractValidationException("RENAMED ChangeFact must include oldPath at " + path);
            }
            if (hasSources) {
                for (JsonNode ref : chg.path("sourceRefs")) {
                    JsonNode target = sourcesById.get(ref.asText());
                    if (target == null) {
                        throw new ContractValidationException(
                                path + ".sourceRefs cites unknown/unsubmitted sourceId '" + ref.asText() + "'");
                    }
                    if (target.has("side")) {
                        String side = target.get("side").asText();
                        if ("DELETED".equals(type) && !"BASELINE".equals(side)) {
                            throw new ContractValidationException(
                                    path + " (DELETED) must cite BASELINE source chunks, got " + side);
                        }
                        if ("ADDED".equals(type) && !"WORKTREE".equals(side)) {
                            throw new ContractValidationException(
                                    path + " (ADDED) must cite WORKTREE source chunks, got " + side);
                        }
                    }
                }
            }
        }

        Set<String> impactIds = new HashSet<>();
        for (int i = 0; i < impacts.size(); i++) {
            JsonNode imp = impacts.get(i);
            String path = "$.impacts[" + i + "]";
            String iid = imp.path("impactId").asText();
            if (!impactIds.add(iid)) {
                throw new ContractValidationException("Duplicate impactId '" + iid + "' at " + path);
            }
            if (hasSources) {
                for (JsonNode ref : imp.path("sourceRefs")) {
                    if (!sourcesById.containsKey(ref.asText())) {
                        throw new ContractValidationException(
                                path + ".sourceRefs cites unknown/unsubmitted sourceId '" + ref.asText() + "'");
                    }
                }
            }
            if (imp.has("changeIds")) {
                for (JsonNode cidNode : imp.get("changeIds")) {
                    String cid = cidNode.asText();
                    String targetType = changeTypesById.get(cid);
                    if (targetType == null) {
                        throw new ContractValidationException(
                                path + ".changeIds cites unknown changeId '" + cid + "'");
                    }
                    if ("NO_NET_CHANGE".equals(targetType) || "SKIPPED".equals(targetType)) {
                        throw new ContractValidationException(
                                path + ".changeIds must not cite " + targetType + " fact '" + cid + "'");
                    }
                }
            }
        }
        return sourcesById;
    }

    private static void validateFixtureResponseSchema(
            String method, String routePath, String scenarioName, JsonNode fixtureResp, JsonNode operation) {
        String status = Integer.toString(fixtureResp.path("status").asInt());
        JsonNode schema = operation.path("responses").path(status)
                .path("content").path("application/json").path("schema");
        assertFalse(schema.isMissingNode(),
                () -> "Missing response schema for " + method + " " + routePath + " status " + status);
        validateAgainstSchema(fixtureResp.path("body"), schema,
                method + " " + routePath + " [" + scenarioName + "]");
    }

    static void validateNamedSchema(JsonNode value, String schemaName) {
        JsonNode schema = schemas.get(schemaName);
        if (schema == null || schema.isMissingNode()) {
            throw new IllegalArgumentException("Unknown schema: " + schemaName);
        }
        validateAgainstSchema(value, schema, "$(" + schemaName + ")");
    }

    private static void validateAgainstSchema(JsonNode value, JsonNode schema, String jsonPath) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            throw new ContractValidationException("Null or missing value at " + jsonPath);
        }
        JsonNode resolved = resolveRef(schema);

        if (resolved.has("type")) {
            String type = resolved.get("type").asText();
            switch (type) {
                case "object" -> validateObject(value, resolved, jsonPath);
                case "array" -> validateArray(value, resolved, jsonPath);
                case "string" -> validateString(value, resolved, jsonPath);
                case "integer" -> validateInteger(value, resolved, jsonPath);
                case "boolean" -> {
                    if (!value.isBoolean()) {
                        throw new ContractValidationException(jsonPath + ": expected boolean");
                    }
                }
                default -> throw new ContractValidationException(jsonPath + ": unsupported type " + type);
            }
        } else {
            validateConstraintsWithoutExplicitType(value, resolved, jsonPath);
        }

        validateComposition(value, resolved, jsonPath);
    }

    private static void validateConstraintsWithoutExplicitType(JsonNode value, JsonNode schema, String jsonPath) {
        if (schema.has("required") || schema.has("properties")) {
            if (!value.isObject()) {
                throw new ContractValidationException(jsonPath + ": expected object");
            }
            JsonNode required = schema.path("required");
            if (required.isArray()) {
                for (JsonNode req : required) {
                    String name = req.asText();
                    if (!value.has(name) || value.get(name).isNull()) {
                        throw new ContractValidationException(jsonPath + ": missing required field '" + name + "'");
                    }
                }
            }
            JsonNode props = schema.path("properties");
            if (props.isObject()) {
                for (var e : props.properties()) {
                    if (value.has(e.getKey()) && !value.get(e.getKey()).isNull()) {
                        validateAgainstSchema(value.get(e.getKey()), e.getValue(), jsonPath + "." + e.getKey());
                    }
                }
            }
        }
    }

    private static void validateComposition(JsonNode value, JsonNode schema, String jsonPath) {
        if (schema.has("allOf")) {
            for (int i = 0; i < schema.get("allOf").size(); i++) {
                validateAgainstSchema(value, schema.get("allOf").get(i), jsonPath + "(allOf[" + i + "])");
            }
        }
        if (schema.has("anyOf")) {
            boolean anyMatched = false;
            for (JsonNode branch : schema.get("anyOf")) {
                if (matchesSchema(value, branch)) {
                    anyMatched = true;
                    break;
                }
            }
            if (!anyMatched) {
                throw new ContractValidationException(jsonPath + ": matched 0 branches of anyOf");
            }
        }
        if (schema.has("oneOf")) {
            int matchedCount = 0;
            for (JsonNode branch : schema.get("oneOf")) {
                if (matchesSchema(value, branch)) {
                    matchedCount++;
                }
            }
            if (matchedCount != 1) {
                throw new ContractValidationException(
                        jsonPath + ": expected exactly 1 matching branch in oneOf, got " + matchedCount);
            }
        }
        if (schema.has("not")) {
            if (matchesSchema(value, schema.get("not"))) {
                throw new ContractValidationException(jsonPath + ": matched forbidden 'not' sub-schema");
            }
        }
    }

    private static boolean matchesSchema(JsonNode value, JsonNode subSchema) {
        try {
            validateAgainstSchema(value, subSchema, "$sub");
            return true;
        } catch (ContractValidationException e) {
            return false;
        }
    }

    private static void validateObject(JsonNode value, JsonNode schema, String jsonPath) {
        if (!value.isObject()) {
            throw new ContractValidationException(jsonPath + ": expected object");
        }
        JsonNode required = schema.path("required");
        if (required.isArray()) {
            for (JsonNode req : required) {
                String field = req.asText();
                if (!value.has(field) || value.get(field).isNull()) {
                    throw new ContractValidationException(jsonPath + ": missing required property '" + field + "'");
                }
            }
        }
        JsonNode properties = schema.path("properties");
        Set<String> allowed = new HashSet<>();
        if (properties.isObject()) {
            properties.fieldNames().forEachRemaining(allowed::add);
        }
        boolean allowAdditional = schema.path("additionalProperties").asBoolean(true);
        for (Map.Entry<String, JsonNode> entry : value.properties()) {
            if (!allowed.contains(entry.getKey())) {
                if (!allowAdditional) {
                    throw new ContractValidationException(
                            jsonPath + ": unexpected additional property '" + entry.getKey() + "'");
                }
                continue;
            }
            validateAgainstSchema(entry.getValue(), properties.get(entry.getKey()), jsonPath + "." + entry.getKey());
        }
    }

    private static void validateArray(JsonNode value, JsonNode schema, String jsonPath) {
        if (!value.isArray()) {
            throw new ContractValidationException(jsonPath + ": expected array");
        }
        if (schema.has("minItems") && value.size() < schema.get("minItems").asInt()) {
            throw new ContractValidationException(
                    jsonPath + ": size " + value.size() + " < minItems " + schema.get("minItems").asInt());
        }
        if (schema.has("maxItems") && value.size() > schema.get("maxItems").asInt()) {
            throw new ContractValidationException(
                    jsonPath + ": size " + value.size() + " > maxItems " + schema.get("maxItems").asInt());
        }
        if (schema.has("items")) {
            for (int i = 0; i < value.size(); i++) {
                validateAgainstSchema(value.get(i), schema.get("items"), jsonPath + "[" + i + "]");
            }
        }
    }

    private static void validateString(JsonNode value, JsonNode schema, String jsonPath) {
        if (!value.isTextual()) {
            throw new ContractValidationException(jsonPath + ": expected string");
        }
        String text = value.asText();
        int codePoints = text.codePointCount(0, text.length());
        if (schema.has("minLength")) {
            int min = schema.get("minLength").asInt();
            if (codePoints < min || (min > 0 && text.isBlank())) {
                throw new ContractValidationException(jsonPath + ": string violates non-blank minLength " + min);
            }
        }
        if (schema.has("maxLength") && codePoints > schema.get("maxLength").asInt()) {
            throw new ContractValidationException(jsonPath + ": string exceeds maxLength");
        }
        if (schema.has("pattern") && !Pattern.matches(schema.get("pattern").asText(), text)) {
            throw new ContractValidationException(jsonPath + ": string does not match pattern");
        }
        if (schema.has("enum")) {
            boolean ok = false;
            for (JsonNode item : schema.get("enum")) {
                if (text.equals(item.asText())) {
                    ok = true;
                    break;
                }
            }
            if (!ok) {
                throw new ContractValidationException(jsonPath + ": invalid enum value '" + text + "'");
            }
        }
        if ("date-time".equals(schema.path("format").asText())) {
            try {
                OffsetDateTime.parse(text);
            } catch (DateTimeParseException e) {
                throw new ContractValidationException(jsonPath + ": invalid ISO-8601 date-time");
            }
        }
    }

    private static void validateInteger(JsonNode value, JsonNode schema, String jsonPath) {
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new ContractValidationException(jsonPath + ": expected 32-bit integer");
        }
        int num = value.intValue();
        if (schema.has("minimum") && num < schema.get("minimum").asInt()) {
            throw new ContractValidationException(jsonPath + ": integer < minimum");
        }
        if (schema.has("maximum") && num > schema.get("maximum").asInt()) {
            throw new ContractValidationException(jsonPath + ": integer > maximum");
        }
    }

    private static JsonNode resolveRef(JsonNode schema) {
        if (!schema.has("$ref")) {
            return schema;
        }
        String ref = schema.get("$ref").asText();
        if (!ref.startsWith("#/")) {
            throw new ContractValidationException("Unsupported $ref: " + ref);
        }
        JsonNode current = openApi;
        for (String segment : ref.substring(2).split("/")) {
            current = current.path(segment);
            if (current.isMissingNode()) {
                throw new ContractValidationException("Unresolved $ref: " + ref);
            }
        }
        return current;
    }

    private static JsonNode getJson(String path, String scenario) throws Exception {
        HttpResponse<String> response = request("GET", path, scenario);
        assertEquals(200, response.statusCode(), () -> "Expected 200 for GET " + path + " [" + scenario + "]");
        assertEquals("FIXTURE", response.headers().firstValue("X-DevCheck-Mode").orElseThrow());
        return JSON.readTree(response.body());
    }

    private static HttpResponse<String> request(String method, String path, String scenario) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path))
                    .method(method, HttpRequest.BodyPublishers.noBody());
            if (scenario != null) {
                builder.header("X-DevCheck-Fixture", scenario);
            }
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode readResource(String resourcePath) throws IOException {
        try (InputStream in = Objects.requireNonNull(
                ChangeContract03Test.class.getResourceAsStream(resourcePath),
                "Missing resource " + resourcePath)) {
            return JSON.readTree(in);
        }
    }

    private static <E extends Enum<E>> Set<String> enumNames(Class<E> type) {
        return Arrays.stream(type.getEnumConstants())
                .map(Enum::name)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> schemaEnumValues(JsonNode schemaNode) {
        Set<String> values = new LinkedHashSet<>();
        for (JsonNode item : schemaNode.path("enum")) {
            values.add(item.asText());
        }
        return values;
    }

    private static Set<String> requiredFields(String schemaName) {
        Set<String> fields = new HashSet<>();
        for (JsonNode item : schemas.path(schemaName).path("required")) {
            fields.add(item.asText());
        }
        return fields;
    }

    private static List<String> toStringList(JsonNode arrayNode) {
        List<String> list = new ArrayList<>();
        for (JsonNode item : arrayNode) {
            list.add(item.asText());
        }
        return list;
    }

    private static final class ContractValidationException extends RuntimeException {
        ContractValidationException(String message) {
            super(message);
        }
    }
}
