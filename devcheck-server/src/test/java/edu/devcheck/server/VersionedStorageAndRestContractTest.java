package edu.devcheck.server;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.server.rest.ApiExceptionMappers;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.DevCheckJson;
import edu.devcheck.server.support.OpenApiSchemaValidator;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import edu.devcheck.server.persistence.SchemaMigrator;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionedStorageAndRestContractTest {
    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);
    private static final String COMMIT_SHA = "c".repeat(40);

    @Test
    void upgradesExistingV1MappingsWithoutLosingReviewedKeys() throws Exception {
        String url = "jdbc:h2:mem:legacy_" + java.util.UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        JdbcDataSource legacy = new JdbcDataSource();
        legacy.setURL(url);
        legacy.setUser("sa");
        legacy.setPassword("");
        try (var connection = legacy.getConnection(); var sql = connection.createStatement()) {
            for (String statement : SchemaMigrator.splitSqlStatements(SchemaMigrator.loadMigrationSql())) {
                sql.execute(statement);
            }
            sql.execute("INSERT INTO projects(id, name, created_at) VALUES ('p','legacy',CURRENT_TIMESTAMP)");
            sql.execute("INSERT INTO acceptance_criteria VALUES ('a','p','AC',1,'price','[]',CURRENT_TIMESTAMP)");
            sql.execute("INSERT INTO acceptance_mappings VALUES "
                    + "('m','p','AC',1,'[\"A#old\"]','reviewer',CURRENT_TIMESTAMP,0)");
        }
        try (TestServerStack upgraded = TestServerStack.restartOnExistingUrl(url, 2, 5000)) {
            var old = upgraded.projectRepository.findMappings("p", "AC", 1).getFirst();
            assertEquals(1, old.mappingVersion());
            assertEquals("A#old", old.requiredTestcaseKeys().getFirst());
            upgraded.projectResource.saveMapping("p", """
                    {"acId":"AC","revision":1,"requiredTestcaseKeys":["A#new"],"reviewer":"r","mappingVersion":1}
                    """);
        }
        try (TestServerStack restarted = TestServerStack.restartOnExistingUrl(url, 2, 5000)) {
            var history = restarted.projectRepository.mappingHistory("p", "AC", 1);
            assertEquals(2, history.size());
            assertEquals("A#new", history.getLast().requiredTestcaseKeys().getFirst());
        }
    }

    @Test
    void healthLiveAndReadyReflectRealDatabaseConnectivityAndNeverReturnFixture() throws Exception {
        try (TestServerStack stack = TestServerStack.create("health_" + UUID.randomUUID())) {
            Response live = invoke(() -> stack.healthResource.live());
            assertEquals(200, live.getStatus());
            JsonNode liveBody = parseAndValidate(live, "Health");
            assertEquals("UP", liveBody.path("status").asText());
            assertEquals("REAL", liveBody.path("mode").asText());

            Response ready = invoke(() -> stack.healthResource.ready());
            assertEquals(200, ready.getStatus());
            JsonNode readyBody = parseAndValidate(ready, "Health");
            assertEquals("UP", readyBody.path("status").asText());
            assertEquals("REAL", readyBody.path("mode").asText());

            // Simulate database outage
            stack.dataSourceProvider.setOverrideDataSource(new BrokenDataSource());
            Response degraded = invoke(() -> stack.healthResource.ready());
            assertEquals(503, degraded.getStatus());
            JsonNode degradedBody = parseAndValidate(degraded, "Health");
            assertEquals("DOWN", degradedBody.path("status").asText());
            assertEquals("REAL", degradedBody.path("mode").asText());
        }
    }

    @Test
    void enforcesCriterionVersioningSnapshotImmutabilityMappingsAndDefault503Guard() throws Exception {
        String dbName = "versioning_" + UUID.randomUUID();
        String projectId;
        String snap1Id;
        String snap2Id;
        String jdbcUrl;

        try (TestServerStack stack = TestServerStack.create(dbName)) {
            jdbcUrl = stack.jdbcUrl;

            // Missing project returns 404 Error JSON
            Response missingProj = invoke(() -> stack.projectResource.getProject("proj-missing"));
            assertEquals(404, missingProj.getStatus());
            assertEquals("NOT_FOUND", parseAndValidate(missingProj, "Error").path("code").asText());

            // Create project
            Response createProj = invoke(() -> stack.projectResource.createProject("{\"name\":\"DevCheck Price Demo\"}"));
            assertEquals(201, createProj.getStatus());
            JsonNode projNode = parseAndValidate(createProj, "Project");
            projectId = projNode.path("projectId").asText();

            // List projects
            Response listProj = invoke(() -> stack.projectResource.listProjects());
            assertEquals(200, listProj.getStatus());
            JsonNode listNode = DevCheckJson.readTreeStrict((String) listProj.getEntity());
            OpenApiSchemaValidator.validateArrayOf(listNode, "Project");
            assertEquals(1, listNode.size());

            // ProjectState initially omits latestSnapshotId
            Response initialState = invoke(() -> stack.projectResource.getProject(projectId));
            assertEquals(200, initialState.getStatus());
            JsonNode initialStateNode = parseAndValidate(initialState, "ProjectState");
            assertFalse(initialStateNode.has("latestSnapshotId"));
            assertEquals(0, initialStateNode.path("criteria").size());

            // AC-03: Create AC rev 1 (expectedRevision = 0)
            Response acRev1Resp = invoke(() -> stack.projectResource.saveCriterion(projectId, """
                    {
                      "acId": "AC-PRICE-01",
                      "text": "价格不得为负",
                      "expectedRevision": 0,
                      "selectedPaths": ["src/main/java/demo/Price.java"]
                    }
                    """));
            assertEquals(201, acRev1Resp.getStatus());
            JsonNode acRev1 = parseAndValidate(acRev1Resp, "Criterion");
            assertEquals(1, acRev1.path("revision").asInt());

            // AC-03: Duplicate creation with expectedRevision = 0 rejected with 409 SNAPSHOT_CONFLICT
            Response dupAc = invoke(() -> stack.projectResource.saveCriterion(projectId, """
                    {
                      "acId": "AC-PRICE-01",
                      "text": "重复创建",
                      "expectedRevision": 0,
                      "selectedPaths": ["src/main/java/demo/Price.java"]
                    }
                    """));
            assertEquals(409, dupAc.getStatus());
            assertEquals("SNAPSHOT_CONFLICT", parseAndValidate(dupAc, "Error").path("code").asText());

            // AC-03: Blank text rejected with 400 INVALID_INPUT
            Response blankAc = invoke(() -> stack.projectResource.saveCriterion(projectId, """
                    {
                      "acId": "AC-PRICE-02",
                      "text": "   ",
                      "expectedRevision": 0,
                      "selectedPaths": []
                    }
                    """));
            assertEquals(400, blankAc.getStatus());
            assertEquals("INVALID_INPUT", parseAndValidate(blankAc, "Error").path("code").asText());

            // Save mapping for AC-PRICE-01 rev 1
            Response mapRev1Resp = invoke(() -> stack.projectResource.saveMapping(projectId, """
                    {
                      "acId": "AC-PRICE-01",
                      "revision": 1,
                      "requiredTestcaseKeys": ["demo.PriceTest#rejectsNegative"],
                      "reviewer": "part2-reviewer"
                    }
                    """));
            assertEquals(201, mapRev1Resp.getStatus());
            parseAndValidate(mapRev1Resp, "Mapping");

            // Conflicting overwrite of rev 1 mapping rejected with 409 SNAPSHOT_CONFLICT
            Response conflictingMap = invoke(() -> stack.projectResource.saveMapping(projectId, """
                    {
                      "acId": "AC-PRICE-01",
                      "revision": 1,
                      "requiredTestcaseKeys": ["demo.PriceTest#differentMethod"],
                      "reviewer": "part2-reviewer"
                    }
                    """));
            assertEquals(409, conflictingMap.getStatus());
            assertEquals("SNAPSHOT_CONFLICT", parseAndValidate(conflictingMap, "Error").path("code").asText());

            // AC-03 & AC-04: Update AC to rev 2 (expectedRevision = 1)
            Response acRev2Resp = invoke(() -> stack.projectResource.saveCriterion(projectId, """
                    {
                      "acId": "AC-PRICE-01",
                      "text": "价格不得为负且不能超过上限",
                      "expectedRevision": 1,
                      "selectedPaths": ["src/main/java/demo/Price.java", "src/main/java/demo/Limit.java"]
                    }
                    """));
            assertEquals(201, acRev2Resp.getStatus());
            JsonNode acRev2 = parseAndValidate(acRev2Resp, "Criterion");
            assertEquals(2, acRev2.path("revision").asInt());

            // Stale expectedRevision = 1 now rejected with 409 SNAPSHOT_CONFLICT
            Response staleUpdate = invoke(() -> stack.projectResource.saveCriterion(projectId, """
                    {
                      "acId": "AC-PRICE-01",
                      "text": "过期更新",
                      "expectedRevision": 1,
                      "selectedPaths": ["src/main/java/demo/Price.java"]
                    }
                    """));
            assertEquals(409, staleUpdate.getStatus());

            // Verify current GET returns rev 2 while historical ?revision=1 preserves rev 1 untouched
            JsonNode currentCrit = parseAndValidate(
                    invoke(() -> stack.projectResource.getCriterion(projectId, "AC-PRICE-01", null)), "Criterion");
            assertEquals(2, currentCrit.path("revision").asInt());
            assertEquals("价格不得为负且不能超过上限", currentCrit.path("text").asText());

            JsonNode historicalCrit = parseAndValidate(
                    invoke(() -> stack.projectResource.getCriterion(projectId, "AC-PRICE-01", "1")), "Criterion");
            assertEquals(1, historicalCrit.path("revision").asInt());
            assertEquals("价格不得为负", historicalCrit.path("text").asText());

            // Current mappings must NOT reuse rev 1 mapping after AC bumped to rev 2; historical ?revision=1 still available
            Response currentMappingsEmpty = invoke(() -> stack.projectResource.getMappings(projectId, null, null));
            assertEquals(200, currentMappingsEmpty.getStatus());
            assertEquals(0, DevCheckJson.readTreeStrict((String) currentMappingsEmpty.getEntity()).size());

            Response rev1Mappings = invoke(() -> stack.projectResource.getMappings(projectId, "AC-PRICE-01", "1"));
            assertEquals(200, rev1Mappings.getStatus());
            JsonNode rev1MappingsArr = DevCheckJson.readTreeStrict((String) rev1Mappings.getEntity());
            OpenApiSchemaValidator.validateArrayOf(rev1MappingsArr, "Mapping");
            assertEquals(1, rev1MappingsArr.size());

            // AC-04: Create immutable snapshots S1 and S2
            Response snap1Resp = invoke(() -> stack.projectResource.createSnapshot(projectId, """
                    {
                      "manifest": [{"path": "src/main/java/demo/Price.java", "sha256": "%s"}],
                      "chunks": [{"sourceId": "chunk-1", "path": "src/main/java/demo/Price.java", "startLine": 1, "text": "class Price {}"}]
                    }
                    """.formatted(SHA_A), null));
            assertEquals(201, snap1Resp.getStatus());
            snap1Id = parseAndValidate(snap1Resp, "Snapshot").path("snapshotId").asText();

            Response snap2Resp = invoke(() -> stack.projectResource.createSnapshot(projectId, """
                    {
                      "manifest": [{"path": "src/main/java/demo/Price.java", "sha256": "%s"}],
                      "chunks": [{"sourceId": "chunk-1", "path": "src/main/java/demo/Price.java", "startLine": 1, "text": "class Price { int v; }"}]
                    }
                    """.formatted(SHA_B), null));
            assertEquals(201, snap2Resp.getStatus());
            snap2Id = parseAndValidate(snap2Resp, "Snapshot").path("snapshotId").asText();
            assertNotEquals(snap1Id, snap2Id);

            // Conflict check on duplicate manifest paths in snapshot
            Response conflictSnap = invoke(() -> stack.projectResource.createSnapshot(projectId, """
                    {
                      "manifest": [
                        {"path": "src/main/java/demo/Price.java", "sha256": "%s"},
                        {"path": "src/main/java/demo/Price.java", "sha256": "%s"}
                      ],
                      "chunks": []
                    }
                    """.formatted(SHA_A, SHA_B), null));
            assertEquals(409, conflictSnap.getStatus());
            assertEquals("SNAPSHOT_CONFLICT", parseAndValidate(conflictSnap, "Error").path("code").asText());

            // Conflict check on overwriting an existing snapshot ID via X-DevCheck-Snapshot-Id
            HttpHeaders conflictHeaders = headersOf(Map.of("X-DevCheck-Snapshot-Id", snap1Id));
            Response overwriteSnap = invoke(() -> stack.projectResource.createSnapshot(projectId, """
                    {
                      "manifest": [{"path": "src/main/java/demo/Price.java", "sha256": "%s"}],
                      "chunks": []
                    }
                    """.formatted(SHA_B), conflictHeaders));
            assertEquals(409, overwriteSnap.getStatus());

            // M1 Default Production Guard: unregistered DRAFT, CHANGE, and POST /runs MUST return 503 NOT_IMPLEMENTED
            Response draft503 = invoke(() -> stack.projectResource.submitDraftJob(projectId, """
                    {
                      "snapshotId": "%s",
                      "acId": "AC-PRICE-01",
                      "revision": 2,
                      "idempotencyKey": "m1-prod-draft"
                    }
                    """.formatted(snap2Id), null));
            assertEquals(503, draft503.getStatus());
            assertEquals("NOT_IMPLEMENTED", parseAndValidate(draft503, "Error").path("code").asText());

            Response change503 = invoke(() -> stack.projectResource.submitChangeJob(projectId, """
                    {
                      "baselineCommitSha": "%s",
                      "workingTreeSnapshotId": "tree-1",
                      "idempotencyKey": "m1-prod-change",
                      "changes": [],
                      "impacts": [],
                      "sources": []
                    }
                    """.formatted(COMMIT_SHA), null));
            assertEquals(503, change503.getStatus());
            assertEquals("NOT_IMPLEMENTED", parseAndValidate(change503, "Error").path("code").asText());

            // DEV-005: this default production deployment carries the deterministic run evaluator.
            // A tampered report hash is an upload error and must not produce any verdict.
            String runXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<testsuite name=\"demo.PriceTest\" tests=\"1\">"
                    + "<testcase name=\"rejectsNegative\" classname=\"demo.PriceTest\"/></testsuite>";
            String runXmlHash = edu.devcheck.contracts.ContentHashes.utf8(runXml);
            Response tamperedRun = invoke(() -> stack.projectResource.submitRun(projectId,
                    testRunJson("run-prod-tampered", snap2Id, "AC-PRICE-01", 2, SHA_B, runXml)));
            assertEquals(400, tamperedRun.getStatus());
            assertEquals("INVALID_INPUT", parseAndValidate(tamperedRun, "Error").path("code").asText());

            // GET /acceptance-reports and GET /change-reports query real DB (empty list, never fake fixture!)
            Response accReports = invoke(() -> stack.projectResource.getAcceptanceReports(projectId, null, null, null, null));
            assertEquals(200, accReports.getStatus());
            assertEquals("[]", accReports.getEntity());

            Response chgReports = invoke(() -> stack.projectResource.getChangeReports(projectId, null, null));
            assertEquals(200, chgReports.getStatus());
            assertEquals("[]", chgReports.getEntity());

            // A hash-consistent run for AC-PRICE-01 rev2 (no current mapping) is evaluated
            // deterministically: NO_MAPPING => NEEDS_EVIDENCE, and the report becomes queryable.
            Response evaluatedRun = invoke(() -> stack.projectResource.submitRun(projectId,
                    testRunJson("run-prod-1", snap2Id, "AC-PRICE-01", 2, runXmlHash, runXml)));
            assertEquals(201, evaluatedRun.getStatus());
            JsonNode evaluatedReports = DevCheckJson.readTreeStrict((String) evaluatedRun.getEntity());
            OpenApiSchemaValidator.validateArrayOf(evaluatedReports, "AcceptanceReport");
            assertEquals(1, evaluatedReports.size());
            assertEquals("NEEDS_EVIDENCE", evaluatedReports.get(0).path("status").asText());
            assertTrue(evaluatedReports.get(0).path("reasonCodes").toString().contains("NO_MAPPING"));

            Response accReportsAfter = invoke(() -> stack.projectResource.getAcceptanceReports(projectId, null, null, null, null));
            assertEquals(200, accReportsAfter.getStatus());
            assertEquals(1, DevCheckJson.readTreeStrict((String) accReportsAfter.getEntity()).size());
        }

        // AC-17: Restart server stack against the same database URL (re-running V1__init_schema.sql idempotently)
        try (TestServerStack restarted = TestServerStack.restartOnExistingUrl(jdbcUrl, 2, 5_000L)) {
            JsonNode state = parseAndValidate(
                    invoke(() -> restarted.projectResource.getProject(projectId)), "ProjectState");
            assertEquals(snap2Id, state.path("latestSnapshotId").asText());
            assertEquals(1, state.path("criteria").size());
            assertEquals(2, state.path("criteria").get(0).path("revision").asInt());

            JsonNode rev1 = parseAndValidate(
                    invoke(() -> restarted.projectResource.getCriterion(projectId, "AC-PRICE-01", "1")), "Criterion");
            assertEquals("价格不得为负", rev1.path("text").asText());

            JsonNode snap1 = parseAndValidate(
                    invoke(() -> restarted.projectResource.getSnapshot(projectId, snap1Id)), "Snapshot");
            assertEquals(SHA_A, snap1.path("manifest").get(0).path("sha256").asText());

            JsonNode snap2 = parseAndValidate(
                    invoke(() -> restarted.projectResource.getSnapshot(projectId, snap2Id)), "Snapshot");
            assertEquals(SHA_B, snap2.path("manifest").get(0).path("sha256").asText());

            Response rev1Map = invoke(() -> restarted.projectResource.getMappings(projectId, "AC-PRICE-01", "1"));
            assertEquals(1, DevCheckJson.readTreeStrict((String) rev1Map.getEntity()).size());
        }
    }

    @Test
    void isolatedDeploymentWithoutTheRunHandlerKeeps503NotImplementedPerProcessor() throws Exception {
        System.setProperty("devcheck.run.disabled", "enabled");
        try (TestServerStack stack = TestServerStack.create("run_isolated_" + UUID.randomUUID())) {
            Response createProj = invoke(
                    () -> stack.projectResource.createProject("{\"name\":\"Isolated Run Guard\"}"));
            assertEquals(201, createProj.getStatus());
            String projectId = parseAndValidate(createProj, "Project").path("projectId").asText();

            Response savedCriterion = invoke(() -> stack.projectResource.saveCriterion(projectId, """
                    {"acId":"AC-1","text":"price not negative","expectedRevision":0,"selectedPaths":[]}
                    """));
            assertEquals(201, savedCriterion.getStatus());

            Response snap = invoke(() -> stack.projectResource.createSnapshot(projectId, """
                    {"manifest":[{"path":"src/main/java/demo/Price.java","sha256":"%s"}],"chunks":[]}
                    """.formatted(SHA_A), null));
            assertEquals(201, snap.getStatus());
            String snapshotId = parseAndValidate(snap, "Snapshot").path("snapshotId").asText();

            String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<testsuite name=\"demo.PriceTest\" tests=\"1\">"
                    + "<testcase name=\"rejectsNegative\" classname=\"demo.PriceTest\"/></testsuite>";
            Response runUnimpl = invoke(() -> stack.projectResource.submitRun(projectId,
                    testRunJson("run-isolated-1", snapshotId, "AC-1", 1,
                            edu.devcheck.contracts.ContentHashes.utf8(xml), xml)));
            assertEquals(503, runUnimpl.getStatus());
            assertEquals("NOT_IMPLEMENTED", parseAndValidate(runUnimpl, "Error").path("code").asText());

            Response accReports = invoke(
                    () -> stack.projectResource.getAcceptanceReports(projectId, null, null, null, null));
            assertEquals(200, accReports.getStatus());
            assertEquals("[]", accReports.getEntity());
        } finally {
            System.clearProperty("devcheck.run.disabled");
        }
    }

    private static String testRunJson(String runId, String snapshotId, String acId, int revision,
                                      String reportSha256, String reportXml) {
        java.util.LinkedHashMap<String, Object> run = new java.util.LinkedHashMap<>();
        run.put("runId", runId);
        run.put("snapshotId", snapshotId);
        run.put("testSuiteHash", SHA_A);
        String source = edu.devcheck.contracts.ContentHashes.manifest(Map.of("src/main/java/demo/Price.java", SHA_B));
        run.put("sourceHashBefore", source);
        run.put("sourceHashAfter", source);
        run.put("testHashBefore", SHA_A);
        run.put("testHashAfter", SHA_A);
        run.put("complete", true);
        run.put("exitCode", 0);
        run.put("runStatus", "FINISHED");
        run.put("criteria", List.of(Map.of("acId", acId, "revision", revision)));
        run.put("reports", List.of(Map.of("path", "target/surefire-reports/TEST-Price.xml",
                "sha256", reportSha256, "xml", reportXml)));
        return DevCheckJson.toJson(run);
    }

    private static Response invoke(Supplier<Response> call) {
        try {
            return call.get();
        } catch (DevCheckApiException e) {
            return ApiExceptionMappers.mapDevCheckException(e, null);
        } catch (Throwable t) {
            return ApiExceptionMappers.mapThrowable(t, null);
        }
    }

    private static JsonNode parseAndValidate(Response response, String schemaName) {
        String raw = (String) response.getEntity();
        JsonNode node = DevCheckJson.readTreeStrict(raw);
        OpenApiSchemaValidator.validateNode(node, schemaName);
        return node;
    }

    static HttpHeaders headersOf(Map<String, String> values) {
        MultivaluedMap<String, String> map = new MultivaluedHashMap<>();
        values.forEach(map::putSingle);
        return new HttpHeaders() {
            @Override
            public List<String> getRequestHeader(String name) {
                return map.get(name);
            }

            @Override
            public String getHeaderString(String name) {
                for (Map.Entry<String, List<String>> entry : map.entrySet()) {
                    if (entry.getKey().equalsIgnoreCase(name) && !entry.getValue().isEmpty()) {
                        return entry.getValue().get(0);
                    }
                }
                return null;
            }

            @Override
            public MultivaluedMap<String, String> getRequestHeaders() {
                return map;
            }

            @Override
            public List<jakarta.ws.rs.core.MediaType> getAcceptableMediaTypes() {
                return List.of();
            }

            @Override
            public List<Locale> getAcceptableLanguages() {
                return List.of();
            }

            @Override
            public jakarta.ws.rs.core.MediaType getMediaType() {
                return jakarta.ws.rs.core.MediaType.APPLICATION_JSON_TYPE;
            }

            @Override
            public Locale getLanguage() {
                return Locale.ROOT;
            }

            @Override
            public Map<String, jakarta.ws.rs.core.Cookie> getCookies() {
                return Map.of();
            }

            @Override
            public java.util.Date getDate() {
                return null;
            }

            @Override
            public int getLength() {
                return -1;
            }
        };
    }

    private static final class BrokenDataSource implements DataSource {
        @Override
        public Connection getConnection() throws SQLException {
            throw new SQLException("Simulated PostgreSQL connection refused (password=shouldNotLeak)", "08001");
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            throw new SQLException("Simulated PostgreSQL connection refused", "08001");
        }

        @Override
        public PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) {
        }

        @Override
        public void setLoginTimeout(int seconds) {
        }

        @Override
        public int getLoginTimeout() {
            return 1;
        }

        @Override
        public Logger getParentLogger() {
            return Logger.getGlobal();
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            throw new SQLException("Unsupported");
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return false;
        }
    }
}
