package edu.devcheck.it;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.it.env.DevCheckRuntimeHarness;
import edu.devcheck.it.support.ItHttpClient;
import edu.devcheck.it.support.PostgresInspector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack DEV-002 integration suite running against real WildFly 35 (ROOT.war)
 * and real PostgreSQL 16 (deploy/compose.dev.yaml).
 *
 * <p>Covers:
 * <ul>
 *   <li>PostgreSQL V1 schema migration (all 11 domain tables + schema_migrations)</li>
 *   <li>Health live &amp; ready endpoints (REAL mode, never FIXTURE, plus 503 DOWN when DB unreachable)</li>
 *   <li>Project CRUD, 404 NOT_FOUND, and strict OpenAPI JSON validation (400 INVALID_INPUT on extra fields)</li>
 *   <li>AC-03 &amp; AC-04: versioned AC history, immutable source snapshots, conflict checks, and mappings</li>
 *   <li>M1 production guard per processor: 503 NOT_IMPLEMENTED for unregistered DRAFT / CHANGE handlers;
 *       DEV-005 run evaluation is registered by default and its 503 guard is verified on the isolated
 *       deployment (devcheck.run.disabled) during the restart check</li>
 *   <li>AC-18: bounded async job lifecycle, concurrent execution, and timeout isolation</li>
 *   <li>AC-19: idempotency (same request deduplication vs different payload 409) &amp; short-tx atomic rollback</li>
 *   <li>AC-17: full WildFly server restart persistence against PostgreSQL</li>
 * </ul>
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DevCheckPlatformIT {
    private static final String SHA_V1 = "1111111111111111111111111111111111111111111111111111111111111111";
    private static final String SHA_V2 = "2222222222222222222222222222222222222222222222222222222222222222";
    private static final String BASELINE_SHA_1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String BASELINE_SHA_2 = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    private static DevCheckRuntimeHarness harness;
    private static ItHttpClient http;
    private static PostgresInspector db;

    private static String runTag;
    private static String projectId;
    private static String snapshotIdV1;
    private static String snapshotIdV2;
    private static String persistedDraftJobId;
    private static String persistedDraftId;
    private static String persistedDraftHash;
    private static String persistedChangeJobId;
    private static String persistedChangeReportId;
    private static String persistedRunId;

    @BeforeAll
    static void startEnvironment() {
        runTag = UUID.randomUUID().toString().substring(0, 8);
        harness = new DevCheckRuntimeHarness();
        harness.ensurePostgresReady();
        // Boot WildFly 35 in default production mode (NO test handlers registered)
        harness.startWildFly(Map.of("devcheck.draft.disabled","true", "devcheck.change.disabled","true"));
        http = new ItHttpClient(harness.baseUrl());
        db = new PostgresInspector(harness);
    }

    @AfterAll
    static void tearDownEnvironment() {
        if (http != null) {
            http.close();
        }
        if (harness != null) {
            harness.close();
        }
    }

    @Test
    @Order(1)
    void schemaMigrationAndHealthEndpointsWorkInRealMode() throws Exception {
        assertEquals(1, db.countRows(
                "SELECT COUNT(*) FROM schema_migrations WHERE version = ?", "V2__mapping_history.sql"));
        Set<String> tables = db.listPublicTables();
        Set<String> expectedTables = Set.of(
                "schema_migrations",
                "projects",
                "acceptance_criteria",
                "source_snapshots",
                "test_drafts",
                "acceptance_mappings",
                "test_runs",
                "test_evidences",
                "acceptance_reports",
                "analysis_jobs",
                "change_reports",
                "audit_events"
        );
        for (String expected : expectedTables) {
            assertTrue(tables.contains(expected), () -> "Missing migrated PostgreSQL table: " + expected);
        }
        assertEquals(1, db.countRows(
                "SELECT COUNT(*) FROM schema_migrations WHERE version = ?", "V1__init_schema.sql"));

        JsonNode live = http.get("/api/health/live", "/api/health/live", 200);
        assertEquals("UP", live.path("status").asText());
        assertEquals("REAL", live.path("mode").asText());
        assertNotEquals("FIXTURE", live.path("mode").asText());

        JsonNode ready = http.get("/api/health/ready", "/api/health/ready", 200);
        assertEquals("UP", ready.path("status").asText());
        assertEquals("REAL", ready.path("mode").asText());

        // Verify /api/health/ready returns 503 DOWN when PostgreSQL is unreachable
        Path secondaryDir = harness.runtimeDir().getParent().resolve("wildfly-runtime-unready-" + runTag);
        Path repoRoot = Path.of(System.getProperty("devcheck.it.repo.root", "..")).toAbsolutePath().normalize();
        try (DevCheckRuntimeHarness unreadyHarness =
                     new DevCheckRuntimeHarness(repoRoot, 18180, 29990, secondaryDir)) {
            unreadyHarness.startWildFly(
                    Map.of(),
                    Map.of("DEV_CHECK_DB_URL", "jdbc:postgresql://127.0.0.1:59999/devcheck?connectTimeout=1"),
                    false,
                    false);
            try (ItHttpClient unreadyClient = new ItHttpClient(unreadyHarness.baseUrl())) {
                JsonNode unreadyLive = unreadyClient.get("/api/health/live", "/api/health/live", 200);
                assertEquals("UP", unreadyLive.path("status").asText());
                assertEquals("REAL", unreadyLive.path("mode").asText());

                JsonNode downReady = unreadyClient.get("/api/health/ready", "/api/health/ready", 503);
                assertEquals("DOWN", downReady.path("status").asText());
                assertEquals("REAL", downReady.path("mode").asText());
            }
        } finally {
            deleteQuietly(secondaryDir);
        }
    }

    @Test
    @Order(2)
    void projectCrudNotFoundAndStrictJsonValidation() {
        String projectName = "DevCheck IT Suite " + runTag;
        JsonNode created = http.postJson(
                "/api/projects",
                "/api/projects",
                Map.of("name", projectName),
                201);
        projectId = created.path("projectId").asText();
        assertFalse(projectId.isBlank());
        assertEquals(projectName, created.path("name").asText());

        JsonNode list = http.get("/api/projects", "/api/projects", 200);
        boolean found = false;
        for (JsonNode item : list) {
            if (projectId.equals(item.path("projectId").asText())) {
                assertEquals(projectName, item.path("name").asText());
                found = true;
            }
        }
        assertTrue(found, "Created project must appear in GET /api/projects");

        JsonNode state = http.get("/api/projects/" + projectId, "/api/projects/{projectId}", 200);
        assertEquals(projectId, state.path("project").path("projectId").asText());
        assertEquals(0, state.path("criteria").size());
        assertFalse(state.has("latestSnapshotId"), "New project without snapshots must omit latestSnapshotId");

        JsonNode missing = http.get("/api/projects/unknown-project-" + runTag, "/api/projects/{projectId}", 404);
        assertEquals("NOT_FOUND", missing.path("code").asText());

        // Malformed JSON, blank name, missing required property, and extra property (additionalProperties: false)
        JsonNode malformed = http.postRaw("/api/projects", "/api/projects", "{broken-json", Map.of(), 400);
        assertEquals("INVALID_INPUT", malformed.path("code").asText());

        JsonNode blankName = http.postJson("/api/projects", "/api/projects", Map.of("name", "   "), 400);
        assertEquals("INVALID_INPUT", blankName.path("code").asText());

        JsonNode missingField = http.postRaw("/api/projects", "/api/projects", "{}", Map.of(), 400);
        assertEquals("INVALID_INPUT", missingField.path("code").asText());

        JsonNode extraField = http.postRaw(
                "/api/projects",
                "/api/projects",
                "{\"name\":\"ExtraFieldProject\",\"unexpectedExtra\":123}",
                Map.of(),
                400);
        assertEquals("INVALID_INPUT", extraField.path("code").asText());
    }

    @Test
    @Order(3)
    void ac03AndAc04CriteriaRevisioningSnapshotsAndMappings() {
        String criteriaPath = "/api/projects/" + projectId + "/criteria";
        String criteriaTpl = "/api/projects/{projectId}/criteria";

        // AC-03: Create rev 1 with expectedRevision=0
        JsonNode rev1 = http.postJson(criteriaPath, criteriaTpl, Map.of(
                "acId", "AC-PRICE-01",
                "text", "价格不得为负",
                "expectedRevision", 0,
                "selectedPaths", List.of("src/main/java/demo/Price.java")
        ), 201);
        assertEquals("AC-PRICE-01", rev1.path("acId").asText());
        assertEquals(1, rev1.path("revision").asInt());
        assertEquals("价格不得为负", rev1.path("text").asText());

        // AC-03: Reject duplicate creation with expectedRevision=0 -> 409 SNAPSHOT_CONFLICT
        JsonNode dupCreate = http.postJson(criteriaPath, criteriaTpl, Map.of(
                "acId", "AC-PRICE-01",
                "text", "重复创建",
                "expectedRevision", 0,
                "selectedPaths", List.of("src/main/java/demo/Price.java")
        ), 409);
        assertEquals("SNAPSHOT_CONFLICT", dupCreate.path("code").asText());

        // AC-03: Reject blank text and extra unknown field -> 400 INVALID_INPUT
        JsonNode blankText = http.postJson(criteriaPath, criteriaTpl, Map.of(
                "acId", "AC-BLANK-01",
                "text", "   ",
                "expectedRevision", 0,
                "selectedPaths", List.of("src/main/java/demo/Price.java")
        ), 400);
        assertEquals("INVALID_INPUT", blankText.path("code").asText());

        JsonNode extraCritField = http.postRaw(criteriaPath, criteriaTpl,
                "{\"acId\":\"AC-EXTRA\",\"text\":\"ok\",\"expectedRevision\":0,\"selectedPaths\":[],\"extra\":true}",
                Map.of(), 400);
        assertEquals("INVALID_INPUT", extraCritField.path("code").asText());

        // AC-03 & AC-04: Update AC-PRICE-01 with expectedRevision=1 -> revision 2
        JsonNode rev2 = http.postJson(criteriaPath, criteriaTpl, Map.of(
                "acId", "AC-PRICE-01",
                "text", "价格不得为负且上限为10000",
                "expectedRevision", 1,
                "selectedPaths", List.of("src/main/java/demo/Price.java", "src/main/java/demo/PricePolicy.java")
        ), 201);
        assertEquals(2, rev2.path("revision").asInt());
        assertEquals("价格不得为负且上限为10000", rev2.path("text").asText());
        assertEquals(2, rev2.path("selectedPaths").size());

        // AC-04: Reject stale expectedRevision=1 -> 409 SNAPSHOT_CONFLICT
        JsonNode staleUpdate = http.postJson(criteriaPath, criteriaTpl, Map.of(
                "acId", "AC-PRICE-01",
                "text", "过期编辑",
                "expectedRevision", 1,
                "selectedPaths", List.of("src/main/java/demo/Price.java")
        ), 409);
        assertEquals("SNAPSHOT_CONFLICT", staleUpdate.path("code").asText());

        // Verify current vs historical ?revision=1 (rev 1 preserved untouched!)
        String acGetTpl = "/api/projects/{projectId}/criteria/{acId}";
        JsonNode currentAc = http.get("/api/projects/" + projectId + "/criteria/AC-PRICE-01", acGetTpl, 200);
        assertEquals(2, currentAc.path("revision").asInt());
        assertEquals("价格不得为负且上限为10000", currentAc.path("text").asText());

        JsonNode histRev1 = http.get("/api/projects/" + projectId + "/criteria/AC-PRICE-01?revision=1", acGetTpl, 200);
        assertEquals(1, histRev1.path("revision").asInt());
        assertEquals("价格不得为负", histRev1.path("text").asText());
        assertEquals(1, histRev1.path("selectedPaths").size());

        JsonNode missingRev = http.get("/api/projects/" + projectId + "/criteria/AC-PRICE-01?revision=99", acGetTpl, 404);
        assertEquals("NOT_FOUND", missingRev.path("code").asText());

        // AC-04: Create two immutable source snapshots S1 and S2; verify S1 is never overwritten
        String snapPath = "/api/projects/" + projectId + "/snapshots";
        String snapTpl = "/api/projects/{projectId}/snapshots";

        http.postJson("/api/projects", "/api/projects", Map.of("name", "x".repeat(513)), 400);
        http.postJson(snapPath, snapTpl, Map.of(
                "manifest", List.of(Map.of("path", "Price.java", "sha256", SHA_V1)),
                "chunks", List.of(Map.of("sourceId", "wrong", "path", "Other.java",
                        "startLine", 1, "text", "class Other {}"))), 400);

        JsonNode s1 = http.postJson(snapPath, snapTpl, Map.of(
                "manifest", List.of(Map.of("path", "src/main/java/demo/Price.java", "sha256", SHA_V1)),
                "chunks", List.of(Map.of(
                        "sourceId", "chunk-price-v1",
                        "path", "src/main/java/demo/Price.java",
                        "startLine", 1,
                        "text", "package demo; public record Price(int cents) {}"
                ))
        ), 201);
        snapshotIdV1 = s1.path("snapshotId").asText();
        assertFalse(snapshotIdV1.isBlank());

        JsonNode stateAfterS1 = http.get("/api/projects/" + projectId, "/api/projects/{projectId}", 200);
        assertEquals(snapshotIdV1, stateAfterS1.path("latestSnapshotId").asText());

        JsonNode s2 = http.postJson(snapPath, snapTpl, Map.of(
                "manifest", List.of(
                        Map.of("path", "src/main/java/demo/Price.java", "sha256", SHA_V2),
                        Map.of("path", "src/main/java/demo/PricePolicy.java", "sha256", SHA_V1)
                ),
                "chunks", List.of(Map.of(
                        "sourceId", "chunk-price-v2",
                        "path", "src/main/java/demo/Price.java",
                        "startLine", 1,
                        "text", "package demo; public record Price(int cents) { public Price { if (cents < 0 || cents > 1000000) throw new IllegalArgumentException(); } }"
                ))
        ), 201);
        snapshotIdV2 = s2.path("snapshotId").asText();
        assertNotEquals(snapshotIdV1, snapshotIdV2);

        JsonNode stateAfterS2 = http.get("/api/projects/" + projectId, "/api/projects/{projectId}", 200);
        assertEquals(snapshotIdV2, stateAfterS2.path("latestSnapshotId").asText());
        assertEquals(1, stateAfterS2.path("criteria").size());
        assertEquals(2, stateAfterS2.path("criteria").get(0).path("revision").asInt());

        String snapGetTpl = "/api/projects/{projectId}/snapshots/{snapshotId}";
        JsonNode readS1 = http.get("/api/projects/" + projectId + "/snapshots/" + snapshotIdV1, snapGetTpl, 200);
        assertEquals(1, readS1.path("manifest").size());
        assertEquals(SHA_V1, readS1.path("manifest").get(0).path("sha256").asText());
        assertEquals("chunk-price-v1", readS1.path("chunks").get(0).path("sourceId").asText());

        JsonNode readS2 = http.get("/api/projects/" + projectId + "/snapshots/" + snapshotIdV2, snapGetTpl, 200);
        assertEquals(2, readS2.path("manifest").size());
        assertEquals("chunk-price-v2", readS2.path("chunks").get(0).path("sourceId").asText());

        JsonNode badShaSnap = http.postJson(snapPath, snapTpl, Map.of(
                "manifest", List.of(Map.of("path", "src/main/java/demo/Price.java", "sha256", "not-a-sha256")),
                "chunks", List.of()
        ), 400);
        assertEquals("INVALID_INPUT", badShaSnap.path("code").asText());

        // AC-04: Snapshot conflict check (409 SNAPSHOT_CONFLICT) must not overwrite existing snapshot S1
        JsonNode dupPathSnap = http.postJson(snapPath, snapTpl, Map.of(
                "manifest", List.of(
                        Map.of("path", "src/main/java/demo/Price.java", "sha256", SHA_V1),
                        Map.of("path", "src/main/java/demo/Price.java", "sha256", SHA_V2)
                ),
                "chunks", List.of()
        ), 409);
        assertEquals("SNAPSHOT_CONFLICT", dupPathSnap.path("code").asText());

        JsonNode overwriteAttempt = http.postJson(
                snapPath,
                snapTpl,
                Map.of(
                        "manifest", List.of(Map.of("path", "src/main/java/demo/Price.java", "sha256", SHA_V2)),
                        "chunks", List.of()
                ),
                Map.of("X-DevCheck-Snapshot-Id", snapshotIdV1),
                409);
        assertEquals("SNAPSHOT_CONFLICT", overwriteAttempt.path("code").asText());

        JsonNode readS1AfterConflict = http.get(
                "/api/projects/" + projectId + "/snapshots/" + snapshotIdV1, snapGetTpl, 200);
        assertEquals(SHA_V1, readS1AfterConflict.path("manifest").get(0).path("sha256").asText());

        JsonNode missingSnap = http.get("/api/projects/" + projectId + "/snapshots/missing-snap", snapGetTpl, 404);
        assertEquals("NOT_FOUND", missingSnap.path("code").asText());

        // Mappings by acId and revision (preserving rev 1 mapping when rev 2 mapping is saved)
        String mapPath = "/api/projects/" + projectId + "/mappings";
        String mapTpl = "/api/projects/{projectId}/mappings";

        http.postJson(mapPath, mapTpl, Map.of(
                "acId", "AC-PRICE-01",
                "revision", 1,
                "requiredTestcaseKeys", List.of("demo.PriceTest#rejectsNegative"),
                "reviewer", "reviewer-rev1"
        ), 201);

        http.postJson(mapPath, mapTpl, Map.of(
                "acId", "AC-PRICE-01",
                "revision", 2,
                "requiredTestcaseKeys", List.of("demo.PriceTest#rejectsNegative", "demo.PriceTest#enforcesCap"),
                "reviewer", "reviewer-rev2"
        ), 201);

        // Mapping against non-existent AC revision -> 409 SNAPSHOT_CONFLICT
        JsonNode badRevMap = http.postJson(mapPath, mapTpl, Map.of(
                "acId", "AC-PRICE-01",
                "revision", 99,
                "requiredTestcaseKeys", List.of("demo.PriceTest#rejectsNegative"),
                "reviewer", "reviewer-invalid"
        ), 409);
        assertEquals("SNAPSHOT_CONFLICT", badRevMap.path("code").asText());

        JsonNode mapRev1 = http.get(mapPath + "?acId=AC-PRICE-01&revision=1", mapTpl, 200);
        assertEquals(1, mapRev1.size());
        assertEquals("reviewer-rev1", mapRev1.get(0).path("reviewer").asText());
        assertEquals(1, mapRev1.get(0).path("requiredTestcaseKeys").size());

        JsonNode mapRev2 = http.get(mapPath + "?acId=AC-PRICE-01&revision=2", mapTpl, 200);
        assertEquals(1, mapRev2.size());
        assertEquals("reviewer-rev2", mapRev2.get(0).path("reviewer").asText());
        assertEquals(2, mapRev2.get(0).path("requiredTestcaseKeys").size());
    }

    @Test
    @Order(4)
    void m1DefaultProductionModeRejectsUnimplementedHandlersAndQueriesRealDb() throws Exception {
        // 1. POST /draft-jobs in default production mode -> 503 NOT_IMPLEMENTED
        String draftJobsPath = "/api/projects/" + projectId + "/draft-jobs";
        String draftJobsTpl = "/api/projects/{projectId}/draft-jobs";

        // Stale AC revision still rejected with 409 SNAPSHOT_CONFLICT
        JsonNode staleDraftReq = http.postJson(draftJobsPath, draftJobsTpl, Map.of(
                "snapshotId", snapshotIdV2,
                "acId", "AC-PRICE-01",
                "revision", 1,
                "idempotencyKey", "prod-stale-" + runTag
        ), 409);
        assertEquals("SNAPSHOT_CONFLICT", staleDraftReq.path("code").asText());

        JsonNode draftUnimpl = http.postJson(draftJobsPath, draftJobsTpl, Map.of(
                "snapshotId", snapshotIdV2,
                "acId", "AC-PRICE-01",
                "revision", 2,
                "idempotencyKey", "prod-draft-" + runTag
        ), 503);
        assertEquals("NOT_IMPLEMENTED", draftUnimpl.path("code").asText());

        // 2. POST /change-jobs in default production mode -> 503 NOT_IMPLEMENTED
        String changeJobsPath = "/api/projects/" + projectId + "/change-jobs";
        String changeJobsTpl = "/api/projects/{projectId}/change-jobs";
        JsonNode changeUnimpl = http.postJson(changeJobsPath, changeJobsTpl,
                sampleChangeJobPayload(BASELINE_SHA_1, "tree-prod-1", "prod-change-" + runTag), 503);
        assertEquals("NOT_IMPLEMENTED", changeUnimpl.path("code").asText());

        // 3. POST /runs: DEV-005 registers the deterministic evaluator in default production mode.
        // A tampered report hash is rejected as an upload error - residual XML can never fake VERIFIED.
        String runsPath = "/api/projects/" + projectId + "/runs";
        String runsTpl = "/api/projects/{projectId}/runs";
        JsonNode tamperedRun = http.postJson(runsPath, runsTpl,
                sampleTestRunPayload("run-prod-" + runTag, snapshotIdV2, "AC-PRICE-01", 2), 400);
        assertEquals("INVALID_INPUT", tamperedRun.path("code").asText());

        // 4. GET /acceptance-reports and GET /change-reports query real PostgreSQL (empty array, never fixture)
        JsonNode accReports = http.get(
                "/api/projects/" + projectId + "/acceptance-reports",
                "/api/projects/{projectId}/acceptance-reports",
                200);
        assertEquals(0, accReports.size());

        JsonNode changeReports = http.get(
                "/api/projects/" + projectId + "/change-reports",
                "/api/projects/{projectId}/change-reports",
                200);
        assertEquals(0, changeReports.size());

        // 5. A hash-consistent upload is evaluated deterministically over real PostgreSQL. Mapping v2
        // requires both rejectsNegative AND enforcesCap; this run only carries rejectsNegative, so the
        // committed verdict must be NEEDS_EVIDENCE with MISSING_TEST - never a fake VERIFIED.
        String prodRunId = "run-prod-eval-" + runTag;
        JsonNode prodRun = http.postJson(runsPath, runsTpl,
                realTestRunPayload(prodRunId, snapshotIdV2, "AC-PRICE-01", 2), 201);
        assertEquals(1, prodRun.size());
        assertEquals("NEEDS_EVIDENCE", prodRun.get(0).path("status").asText());
        assertTrue(prodRun.get(0).path("reasonCodes").toString().contains("MISSING_TEST"));
        assertFalse(prodRun.get(0).path("evidenceIds").isEmpty());
        assertTrue(prodRun.get(0).path("explanation").asText().contains("确定性判定"));

        JsonNode storedProdRun = http.get(
                "/api/projects/" + projectId + "/acceptance-reports?runId=" + prodRunId,
                "/api/projects/{projectId}/acceptance-reports",
                200);
        assertEquals(1, storedProdRun.size());
        assertEquals("NEEDS_EVIDENCE", storedProdRun.get(0).path("status").asText());
        // One report-level evidence row plus one exact-key row for the parsed testcase.
        assertEquals(2, db.countRows("SELECT COUNT(*) FROM test_evidences WHERE run_id = ?", prodRunId));
    }

    @Test
    @Order(5)
    void ac18AsyncJobLifecycleBoundedConcurrencyAndTimeoutIsolation() {
        // Restart WildFly with opt-in scripted test handlers enabled and bounded concurrency=2
        harness.restartWildFly(Map.of(
                "devcheck.test.handlers", "enabled",
                "devcheck.jobs.maxConcurrency", "2",
                "devcheck.jobs.timeoutMs", "2000"
        ));

        String draftJobsPath = "/api/projects/" + projectId + "/draft-jobs";
        String draftJobsTpl = "/api/projects/{projectId}/draft-jobs";

        // 1. Submit normal DRAFT job -> 202, poll until SUCCEEDED
        JsonNode draftAccepted = http.postJson(draftJobsPath, draftJobsTpl, Map.of(
                "snapshotId", snapshotIdV2,
                "acId", "AC-PRICE-01",
                "revision", 2,
                "idempotencyKey", "it-draft-normal-" + runTag
        ), 202);
        persistedDraftJobId = draftAccepted.path("jobId").asText();
        assertEquals("DRAFT", draftAccepted.path("kind").asText());

        JsonNode draftDone = http.pollJobUntilTerminal(persistedDraftJobId, Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", draftDone.path("status").asText());
        JsonNode draftNode = draftDone.path("draft");
        assertEquals("REVIEW_REQUIRED", draftNode.path("status").asText());
        assertEquals(snapshotIdV2, draftNode.path("snapshotId").asText());
        assertEquals("AC-PRICE-01", draftNode.path("acId").asText());
        assertEquals(2, draftNode.path("revision").asInt());
        assertEquals(List.of("chunk-price-v2"), List.of(draftNode.path("sourceRefs").get(0).asText()));
        persistedDraftId = draftNode.path("draftId").asText();
        persistedDraftHash = draftNode.path("draftHash").asText();
        assertFalse(persistedDraftId.isBlank());

        // 2. Submit normal CHANGE job -> 202, poll until SUCCEEDED, and query /change-reports
        String changeJobsPath = "/api/projects/" + projectId + "/change-jobs";
        String changeJobsTpl = "/api/projects/{projectId}/change-jobs";
        JsonNode changeAccepted = http.postJson(changeJobsPath, changeJobsTpl,
                sampleChangeJobPayload(BASELINE_SHA_1, "tree-it-1", "it-change-normal-" + runTag), 202);
        persistedChangeJobId = changeAccepted.path("jobId").asText();
        assertEquals("CHANGE", changeAccepted.path("kind").asText());

        JsonNode changeDone = http.pollJobUntilTerminal(persistedChangeJobId, Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", changeDone.path("status").asText());
        persistedChangeReportId = changeDone.path("changeReport").path("reportId").asText();
        assertEquals(BASELINE_SHA_1, changeDone.path("changeReport").path("baselineCommitSha").asText());

        JsonNode changeHistory = http.get(
                "/api/projects/" + projectId + "/change-reports?baselineCommitSha=" + BASELINE_SHA_1,
                "/api/projects/{projectId}/change-reports",
                200);
        assertEquals(1, changeHistory.size());
        assertEquals(persistedChangeReportId, changeHistory.get(0).path("reportId").asText());

        // 3. Submit TestRun -> 201 and verify /acceptance-reports persistence & filters
        persistedRunId = "run-it-" + runTag;
        JsonNode createdReports = http.postJson(
                "/api/projects/" + projectId + "/runs",
                "/api/projects/{projectId}/runs",
                sampleTestRunPayload(persistedRunId, snapshotIdV2, "AC-PRICE-01", 2),
                201);
        assertEquals(1, createdReports.size());
        assertEquals("VERIFIED", createdReports.get(0).path("status").asText());

        JsonNode queriedAccReports = http.get(
                "/api/projects/" + projectId + "/acceptance-reports?runId=" + persistedRunId
                        + "&snapshotId=" + snapshotIdV2 + "&acId=AC-PRICE-01&revision=2",
                "/api/projects/{projectId}/acceptance-reports",
                200);
        assertEquals(1, queriedAccReports.size());
        assertEquals(persistedRunId, queriedAccReports.get(0).path("runId").asText());

        // 4. Bounded concurrency & timeout isolation (AC-18):
        // Launch a slow job that exceeds its 400ms deadline alongside two normal jobs and a failing job
        JsonNode slowSub = http.postJson(
                draftJobsPath,
                draftJobsTpl,
                Map.of(
                        "snapshotId", snapshotIdV2,
                        "acId", "AC-PRICE-01",
                        "revision", 2,
                        "idempotencyKey", "it-timeout-job-" + runTag
                ),
                Map.of("X-DevCheck-Test-Timeout-Ms", "400", "X-DevCheck-Test-Behavior", "TIMEOUT"),
                202);
        String slowJobId = slowSub.path("jobId").asText();

        JsonNode fast1Sub = http.postJson(
                draftJobsPath,
                draftJobsTpl,
                Map.of(
                        "snapshotId", snapshotIdV2,
                        "acId", "AC-PRICE-01",
                        "revision", 2,
                        "idempotencyKey", "it-concurrent-fast1-" + runTag
                ),
                Map.of("X-DevCheck-Test-Delay-Ms", "120"),
                202);
        JsonNode fast2Sub = http.postJson(
                draftJobsPath,
                draftJobsTpl,
                Map.of(
                        "snapshotId", snapshotIdV2,
                        "acId", "AC-PRICE-01",
                        "revision", 2,
                        "idempotencyKey", "it-concurrent-fast2-" + runTag
                ),
                Map.of("X-DevCheck-Test-Delay-Ms", "120"),
                202);
        JsonNode failSub = http.postJson(
                draftJobsPath,
                draftJobsTpl,
                Map.of(
                        "snapshotId", snapshotIdV2,
                        "acId", "AC-PRICE-01",
                        "revision", 2,
                        "idempotencyKey", "it-fail-handler-" + runTag
                ),
                Map.of("X-DevCheck-Test-Behavior", "FAIL"),
                202);

        JsonNode fast1Terminal = http.pollJobUntilTerminal(fast1Sub.path("jobId").asText(), Duration.ofSeconds(10));
        JsonNode fast2Terminal = http.pollJobUntilTerminal(fast2Sub.path("jobId").asText(), Duration.ofSeconds(10));
        JsonNode slowTerminal = http.pollJobUntilTerminal(slowJobId, Duration.ofSeconds(10));
        JsonNode failTerminal = http.pollJobUntilTerminal(failSub.path("jobId").asText(), Duration.ofSeconds(10));

        assertEquals("SUCCEEDED", fast1Terminal.path("status").asText());
        assertEquals("SUCCEEDED", fast2Terminal.path("status").asText());
        assertEquals("TIMEOUT", slowTerminal.path("status").asText());
        assertEquals("MODEL_TIMEOUT", slowTerminal.path("error").path("code").asText());
        assertFalse(slowTerminal.has("draft"), "Timed-out job must not attach a draft");

        assertEquals("FAILED", failTerminal.path("status").asText());
        assertEquals("INVALID_DRAFT", failTerminal.path("error").path("code").asText());
        assertFalse(failTerminal.has("draft"), "Failed job must not attach a draft");

        JsonNode unknownJob = http.get("/api/jobs/non-existent-job-" + runTag, "/api/jobs/{jobId}", 404);
        assertEquals("NOT_FOUND", unknownJob.path("code").asText());
    }

    @Test
    @Order(6)
    void ac19IdempotencyAndShortTransactionAtomicRollback() throws Exception {
        String draftJobsPath = "/api/projects/" + projectId + "/draft-jobs";
        String draftJobsTpl = "/api/projects/{projectId}/draft-jobs";
        String changeJobsPath = "/api/projects/" + projectId + "/change-jobs";
        String changeJobsTpl = "/api/projects/{projectId}/change-jobs";

        // Add a second criterion AC-ORDER-02 (rev 1) to test idempotency key conflict with different payload
        http.postJson("/api/projects/" + projectId + "/criteria", "/api/projects/{projectId}/criteria", Map.of(
                "acId", "AC-ORDER-02",
                "text", "订单总价与明细一致",
                "expectedRevision", 0,
                "selectedPaths", List.of("src/main/java/demo/Price.java")
        ), 201);

        // 1. Idempotency: same idempotencyKey + identical payload -> same jobId, single result & single AuditEvent
        String idemKey = "idem-dedup-" + runTag;
        Map<String, Object> idemPayload = Map.of(
                "snapshotId", snapshotIdV2,
                "acId", "AC-PRICE-01",
                "revision", 2,
                "idempotencyKey", idemKey
        );
        JsonNode firstSubmit = http.postJson(draftJobsPath, draftJobsTpl, idemPayload,
                Map.of("X-DevCheck-Test-Delay-Ms", "100"), 202);
        JsonNode secondSubmitWhileInFlight = http.postJson(draftJobsPath, draftJobsTpl, idemPayload, 202);
        String dedupJobId = firstSubmit.path("jobId").asText();
        assertEquals(dedupJobId, secondSubmitWhileInFlight.path("jobId").asText(),
                "Duplicate submission with identical idempotencyKey and payload must return the same jobId");

        JsonNode dedupCompleted = http.pollJobUntilTerminal(dedupJobId, Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", dedupCompleted.path("status").asText());

        JsonNode thirdSubmitAfterCompletion = http.postJson(draftJobsPath, draftJobsTpl, idemPayload, 202);
        assertEquals(dedupJobId, thirdSubmitAfterCompletion.path("jobId").asText());

        assertEquals(1, db.countJobsByIdempotencyKey(projectId, "DRAFT", idemKey));
        assertEquals(1, db.countDraftsForJob(dedupJobId), "Duplicate idempotent request must produce only 1 TestDraft");
        assertEquals(1, db.countAuditEventsForJob(dedupJobId), "Duplicate idempotent request must produce only 1 AuditEvent");

        // 2. Idempotency conflict: same idempotencyKey + different payload -> 409 SNAPSHOT_CONFLICT
        JsonNode conflictingDraftIdem = http.postJson(draftJobsPath, draftJobsTpl, Map.of(
                "snapshotId", snapshotIdV2,
                "acId", "AC-ORDER-02",
                "revision", 1,
                "idempotencyKey", idemKey
        ), 409);
        assertEquals("SNAPSHOT_CONFLICT", conflictingDraftIdem.path("code").asText());

        // Also verify CHANGE job idempotency deduplication vs conflict
        String changeIdemKey = "idem-change-" + runTag;
        JsonNode ch1 = http.postJson(changeJobsPath, changeJobsTpl,
                sampleChangeJobPayload(BASELINE_SHA_1, "tree-idem", changeIdemKey), 202);
        JsonNode ch2 = http.postJson(changeJobsPath, changeJobsTpl,
                sampleChangeJobPayload(BASELINE_SHA_1, "tree-idem", changeIdemKey), 202);
        assertEquals(ch1.path("jobId").asText(), ch2.path("jobId").asText());
        http.pollJobUntilTerminal(ch1.path("jobId").asText(), Duration.ofSeconds(10));

        JsonNode chConflict = http.postJson(changeJobsPath, changeJobsTpl,
                sampleChangeJobPayload(BASELINE_SHA_2, "tree-idem-different", changeIdemKey), 409);
        assertEquals("SNAPSHOT_CONFLICT", chConflict.path("code").asText());

        // 3. Fault-injected atomic rollback (AC-19):
        // Case A: Failure injected AFTER TestDraft flush and BEFORE AuditEvent insert
        JsonNode rbBeforeSub = http.postJson(
                draftJobsPath,
                draftJobsTpl,
                Map.of(
                        "snapshotId", snapshotIdV2,
                        "acId", "AC-PRICE-01",
                        "revision", 2,
                        "idempotencyKey", "it-rollback-before-audit-" + runTag
                ),
                Map.of("X-DevCheck-Test-Fault", "ROLLBACK_BEFORE_AUDIT"),
                202);
        String rbBeforeJobId = rbBeforeSub.path("jobId").asText();
        JsonNode rbBeforeDone = http.pollJobUntilTerminal(rbBeforeJobId, Duration.ofSeconds(10));
        assertEquals("FAILED", rbBeforeDone.path("status").asText());
        assertFalse(rbBeforeDone.has("draft"));
        assertEquals(0, db.countDraftsForJob(rbBeforeJobId),
                "Flushed TestDraft must roll back atomically when exception occurs before AuditEvent");
        assertEquals(0, db.countAuditEventsForJob(rbBeforeJobId),
                "No AuditEvent may remain when completion short transaction rolls back");

        // Case B: Failure injected AFTER both TestDraft AND AuditEvent flush in the same short transaction
        JsonNode rbAfterSub = http.postJson(
                draftJobsPath,
                draftJobsTpl,
                Map.of(
                        "snapshotId", snapshotIdV2,
                        "acId", "AC-ORDER-02",
                        "revision", 1,
                        "idempotencyKey", "it-rollback-after-audit-" + runTag
                ),
                Map.of("X-DevCheck-Test-Fault", "ROLLBACK_AFTER_AUDIT"),
                202);
        String rbAfterJobId = rbAfterSub.path("jobId").asText();
        JsonNode rbAfterDone = http.pollJobUntilTerminal(rbAfterJobId, Duration.ofSeconds(10));
        assertEquals("FAILED", rbAfterDone.path("status").asText());
        assertFalse(rbAfterDone.has("draft"));
        assertEquals(0, db.countDraftsForJob(rbAfterJobId),
                "TestDraft must roll back atomically when short transaction fails after AuditEvent flush");
        assertEquals(0, db.countAuditEventsForJob(rbAfterJobId),
                "Flushed AuditEvent must roll back atomically together with TestDraft");

        // Case C: CHANGE job atomic rollback of ChangeReport + AuditEvent
        JsonNode rbChangeSub = http.postJson(
                changeJobsPath,
                changeJobsTpl,
                sampleChangeJobPayload(BASELINE_SHA_2, "tree-rb-" + runTag, "it-change-rollback-" + runTag),
                Map.of("X-DevCheck-Test-Fault", "ROLLBACK_AFTER_AUDIT"),
                202);
        String rbChangeJobId = rbChangeSub.path("jobId").asText();
        JsonNode rbChangeDone = http.pollJobUntilTerminal(rbChangeJobId, Duration.ofSeconds(10));
        assertEquals("FAILED", rbChangeDone.path("status").asText());
        assertFalse(rbChangeDone.has("changeReport"));
        assertEquals(0, db.countChangeReportsForJob(rbChangeJobId),
                "ChangeReport must roll back atomically on completion failure");
        assertEquals(0, db.countAuditEventsForJob(rbChangeJobId),
                "AuditEvent must roll back atomically with ChangeReport");
    }

    @Test
    @Order(7)
    void ac17ServerRestartPreservesAllVersionedHistorySnapshotsMappingsAndJobs() throws Exception {
        assertNotNull(projectId);
        assertNotNull(persistedDraftJobId);
        assertNotNull(persistedChangeJobId);

        // Completely stop WildFly 35 and boot a fresh WildFly JVM in default production mode
        // against the same PostgreSQL 16 instance.
        harness.restartWildFly(Map.of(
                "devcheck.draft.disabled", "true",
                "devcheck.change.disabled", "true",
                "devcheck.run.disabled", "true"));

        // Confirm fresh production JVM is live & ready, and test handlers are no longer active (503 guard restored)
        JsonNode ready = http.get("/api/health/ready", "/api/health/ready", 200);
        assertEquals("UP", ready.path("status").asText());
        assertEquals("REAL", ready.path("mode").asText());

        JsonNode guardRestored = http.postJson(
                "/api/projects/" + projectId + "/draft-jobs",
                "/api/projects/{projectId}/draft-jobs",
                Map.of(
                        "snapshotId", snapshotIdV2,
                        "acId", "AC-PRICE-01",
                        "revision", 2,
                        "idempotencyKey", "post-restart-unimpl-" + runTag
                ),
                503);
        assertEquals("NOT_IMPLEMENTED", guardRestored.path("code").asText());

        // DEV-005: the per-processor 503 guard applies to an isolated deployment without the
        // deterministic run evaluator; committed verdicts from earlier runs stay queryable.
        JsonNode runGuardRestored = http.postJson(
                "/api/projects/" + projectId + "/runs",
                "/api/projects/{projectId}/runs",
                realTestRunPayload("post-restart-run-" + runTag, snapshotIdV2, "AC-PRICE-01", 2),
                503);
        assertEquals("NOT_IMPLEMENTED", runGuardRestored.path("code").asText());

        JsonNode changeGuard = http.postJson("/api/projects/" + projectId + "/change-jobs",
                "/api/projects/{projectId}/change-jobs",
                sampleChangeJobPayload(BASELINE_SHA_1, "tree-after", "disabled-" + runTag), 503);
        assertEquals("NOT_IMPLEMENTED", changeGuard.path("code").asText());

        JsonNode persistedEvalRun = http.get(
                "/api/projects/" + projectId + "/acceptance-reports?runId=run-prod-eval-" + runTag,
                "/api/projects/{projectId}/acceptance-reports",
                200);
        assertEquals(1, persistedEvalRun.size());
        assertEquals("NEEDS_EVIDENCE", persistedEvalRun.get(0).path("status").asText());
        assertEquals(2, db.countRows("SELECT COUNT(*) FROM test_evidences WHERE run_id = ?",
                "run-prod-eval-" + runTag));

        // 1. Read back project state
        JsonNode projectState = http.get("/api/projects/" + projectId, "/api/projects/{projectId}", 200);
        assertEquals(projectId, projectState.path("project").path("projectId").asText());
        assertEquals(snapshotIdV2, projectState.path("latestSnapshotId").asText());
        assertEquals(2, projectState.path("criteria").size());

        // 2. Read back BOTH historical AC rev 1 and current AC rev 2
        String acTpl = "/api/projects/{projectId}/criteria/{acId}";
        JsonNode rev1AfterRestart = http.get(
                "/api/projects/" + projectId + "/criteria/AC-PRICE-01?revision=1", acTpl, 200);
        assertEquals(1, rev1AfterRestart.path("revision").asInt());
        assertEquals("价格不得为负", rev1AfterRestart.path("text").asText());

        JsonNode rev2AfterRestart = http.get(
                "/api/projects/" + projectId + "/criteria/AC-PRICE-01", acTpl, 200);
        assertEquals(2, rev2AfterRestart.path("revision").asInt());
        assertEquals("价格不得为负且上限为10000", rev2AfterRestart.path("text").asText());

        // 3. Read back BOTH immutable snapshots S1 and S2
        String snapTpl = "/api/projects/{projectId}/snapshots/{snapshotId}";
        JsonNode s1AfterRestart = http.get(
                "/api/projects/" + projectId + "/snapshots/" + snapshotIdV1, snapTpl, 200);
        assertEquals(SHA_V1, s1AfterRestart.path("manifest").get(0).path("sha256").asText());

        JsonNode s2AfterRestart = http.get(
                "/api/projects/" + projectId + "/snapshots/" + snapshotIdV2, snapTpl, 200);
        assertEquals(SHA_V2, s2AfterRestart.path("manifest").get(0).path("sha256").asText());

        // 4. Read back BOTH mappings (rev 1 and rev 2)
        String mapTpl = "/api/projects/{projectId}/mappings";
        JsonNode map1AfterRestart = http.get(
                "/api/projects/" + projectId + "/mappings?acId=AC-PRICE-01&revision=1", mapTpl, 200);
        assertEquals(1, map1AfterRestart.size());
        assertEquals("reviewer-rev1", map1AfterRestart.get(0).path("reviewer").asText());

        JsonNode map2AfterRestart = http.get(
                "/api/projects/" + projectId + "/mappings?acId=AC-PRICE-01&revision=2", mapTpl, 200);
        assertEquals(1, map2AfterRestart.size());
        assertEquals("reviewer-rev2", map2AfterRestart.get(0).path("reviewer").asText());

        // 5. Read back completed DRAFT and CHANGE job records and reports
        JsonNode draftJobAfterRestart = http.get(
                "/api/jobs/" + persistedDraftJobId, "/api/jobs/{jobId}", 200);
        assertEquals("SUCCEEDED", draftJobAfterRestart.path("status").asText());
        assertEquals(persistedDraftId, draftJobAfterRestart.path("draft").path("draftId").asText());
        assertEquals(persistedDraftHash, draftJobAfterRestart.path("draft").path("draftHash").asText());
        assertEquals("REVIEW_REQUIRED", draftJobAfterRestart.path("draft").path("status").asText());

        JsonNode recoveredDrafts = http.get("/api/projects/" + projectId + "/drafts",
                "/api/projects/{projectId}/drafts", 200);
        assertTrue(recoveredDrafts.findValuesAsText("draftId").contains(persistedDraftId));

        JsonNode changeJobAfterRestart = http.get(
                "/api/jobs/" + persistedChangeJobId, "/api/jobs/{jobId}", 200);
        assertEquals("SUCCEEDED", changeJobAfterRestart.path("status").asText());
        assertEquals(persistedChangeReportId, changeJobAfterRestart.path("changeReport").path("reportId").asText());

        JsonNode changeReportsAfterRestart = http.get(
                "/api/projects/" + projectId + "/change-reports?baselineCommitSha=" + BASELINE_SHA_1
                        + "&workingTreeSnapshotId=tree-it-1",
                "/api/projects/{projectId}/change-reports",
                200);
        assertEquals(1, changeReportsAfterRestart.size());
        assertEquals("src-price-diff-1", changeReportsAfterRestart.at("/0/sources/0/sourceId").asText());
        assertEquals("package demo; public record Price(int cents) {}",
                changeReportsAfterRestart.at("/0/sources/0/text").asText());
        assertEquals(2, changeReportsAfterRestart.at("/0/criteria/0/revision").asInt());
        assertEquals(persistedChangeReportId, changeReportsAfterRestart.get(0).path("reportId").asText());

        JsonNode accReportsAfterRestart = http.get(
                "/api/projects/" + projectId + "/acceptance-reports?runId=" + persistedRunId,
                "/api/projects/{projectId}/acceptance-reports",
                200);
        assertEquals(1, accReportsAfterRestart.size());
        assertEquals(1, accReportsAfterRestart.at("/0/mappingVersion").asInt());
        assertEquals(SHA_V2, accReportsAfterRestart.at("/0/testSuiteHash").asText());
        assertEquals("2026-12-11T00:00:00Z", accReportsAfterRestart.at("/0/startedAt").asText());
        assertEquals("2026-12-11T00:00:05Z", accReportsAfterRestart.at("/0/endedAt").asText());
        assertEquals("VERIFIED", accReportsAfterRestart.get(0).path("status").asText());
    }

    @Test
    @Order(8)
    void editMappingWithOptimisticVersionAndRecoverHistory() {
        String base = "/api/projects/" + projectId;
        String route = "/api/projects/{projectId}/mappings";
        String path = base + "/mappings";
        http.postJson(base + "/criteria", "/api/projects/{projectId}/criteria",
                Map.of("acId", "AC-EDIT", "text", "Editable", "expectedRevision", 0, "selectedPaths", List.of()), 201);
        JsonNode first = http.postJson(path, route, Map.of("acId", "AC-EDIT", "revision", 1,
                "requiredTestcaseKeys", List.of(), "reviewer", "tester"), 201);
        assertEquals(1, first.path("mappingVersion").asInt());
        var edit = Map.of("acId", "AC-EDIT", "revision", 1, "mappingVersion", 1,
                "requiredTestcaseKeys", List.of("PriceTest#check"), "reviewer", "tester");
        assertEquals(2, http.postJson(path, route, edit, 201).path("mappingVersion").asInt());
        assertEquals(2, http.postJson(path, route, edit, 201).path("mappingVersion").asInt());
        http.postJson(path, route, Map.of("acId", "AC-EDIT", "revision", 1, "mappingVersion", 1,
                "requiredTestcaseKeys", List.of("PriceTest#stale"), "reviewer", "tester"), 409);
        JsonNode current = http.get(path + "?acId=AC-EDIT", route, 200);
        assertEquals(1, current.size());
        assertEquals(2, current.at("/0/mappingVersion").asInt());
        JsonNode history = http.get(path + "/history?acId=AC-EDIT&revision=1", route + "/history", 200);
        assertEquals(2, history.size());
        assertTrue(history.at("/0/requiredTestcaseKeys").isEmpty());
        assertEquals("PriceTest#check", history.at("/1/requiredTestcaseKeys/0").asText());
    }

    private static Map<String, Object> sampleChangeJobPayload(String baselineSha,
                                                              String treeSnapshotId,
                                                              String idempotencyKey) {
        return Map.of(
                "criteria", List.of(Map.of("acId", "AC-PRICE-01", "revision", 2)),
                "baselineCommitSha", baselineSha,
                "workingTreeSnapshotId", treeSnapshotId,
                "idempotencyKey", idempotencyKey,
                "changes", List.of(Map.of(
                        "changeId", "chg-price-1",
                        "path", "src/main/java/demo/Price.java",
                        "type", "MODIFIED",
                        "layers", List.of("UNSTAGED"),
                        "sourceRefs", List.of("src-price-diff-1")
                )),
                "impacts", List.of(Map.of(
                        "impactId", "imp-order-1",
                        "path", "src/main/java/demo/OrderService.java",
                        "reason", "Explicit import of demo.Price",
                        "sourceRefs", List.of("src-price-diff-1")
                )),
                "sources", List.of(Map.of(
                        "sourceId", "src-price-diff-1",
                        "path", "src/main/java/demo/Price.java",
                        "startLine", 1,
                        "text", "package demo; public record Price(int cents) {}"
                ))
        );
    }

    private static String priceTestXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<testsuite name=\"demo.PriceTest\" tests=\"1\">"
                + "<testcase name=\"rejectsNegative\" classname=\"demo.PriceTest\"/></testsuite>";
    }

    /** A hash-consistent TestRun upload that the deterministic evaluator (DEV-005) accepts. */
    private static Map<String, Object> realTestRunPayload(String runId, String snapshotId,
                                                          String acId, int revision) {
        String xml = priceTestXml();
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("runId", runId);
        body.put("startedAt", "2026-12-11T00:00:00Z");
        body.put("endedAt", "2026-12-11T00:00:05Z");
        body.put("snapshotId", snapshotId);
        body.put("testSuiteHash", SHA_V2);
        body.put("sourceHashBefore", reviewedSourceHash());
        body.put("sourceHashAfter", reviewedSourceHash());
        body.put("testHashBefore", SHA_V2);
        body.put("testHashAfter", SHA_V2);
        body.put("complete", true);
        body.put("exitCode", 0);
        body.put("runStatus", "FINISHED");
        body.put("criteria", List.of(Map.of("acId", acId, "revision", revision)));
        body.put("reports", List.of(Map.of(
                "path", "target/surefire-reports/TEST-demo.PriceTest.xml",
                "sha256", edu.devcheck.contracts.ContentHashes.utf8(xml),
                "xml", xml)));
        return body;
    }

    private static String reviewedSourceHash() {
        return edu.devcheck.contracts.ContentHashes.manifest(Map.of(
                "src/main/java/demo/Price.java", SHA_V2, "src/main/java/demo/PricePolicy.java", SHA_V1));
    }

    private static Map<String, Object> sampleTestRunPayload(String runId,
                                                            String snapshotId,
                                                            String acId,
                                                            int revision) {
        return Map.ofEntries(
                Map.entry("runId", runId),
                Map.entry("startedAt", "2026-12-11T00:00:00Z"),
                Map.entry("endedAt", "2026-12-11T00:00:05Z"),
                Map.entry("snapshotId", snapshotId),
                Map.entry("testSuiteHash", SHA_V2),
                Map.entry("sourceHashBefore", reviewedSourceHash()),
                Map.entry("sourceHashAfter", reviewedSourceHash()),
                Map.entry("testHashBefore", SHA_V2),
                Map.entry("testHashAfter", SHA_V2),
                Map.entry("complete", true),
                Map.entry("exitCode", 0),
                Map.entry("runStatus", "FINISHED"),
                Map.entry("criteria", List.of(Map.of("acId", acId, "revision", revision))),
                Map.entry("reports", List.of(Map.of(
                        "path", "target/surefire-reports/TEST-demo.PriceTest.xml",
                        "sha256", SHA_V1,
                        "xml", "<testsuite name=\"demo.PriceTest\" tests=\"2\" failures=\"0\" errors=\"0\" skipped=\"0\"/>"
                )))
        );
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (Exception ignored) {
            // ignore temp dir cleanup failure
        }
    }
}
