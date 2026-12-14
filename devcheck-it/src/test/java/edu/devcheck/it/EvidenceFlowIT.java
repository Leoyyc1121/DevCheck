package edu.devcheck.it;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.it.env.DevCheckRuntimeHarness;
import edu.devcheck.it.support.ItHttpClient;
import edu.devcheck.it.support.PostgresInspector;
import edu.devcheck.local.MavenRunner;
import edu.devcheck.local.Review;
import edu.devcheck.local.Workspace;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DEV-005 end-to-end evidence flow: the real local Maven runner executes a real demo project,
 * the real WildFly 35 + PostgreSQL backend re-parses the produced Surefire XML and commits the
 * deterministic verdicts (VERIFIED / FAILED / NEEDS_EVIDENCE) over REST.
 *
 * <p>Runs in default production mode (no scripted test handlers). The regression scenario keeps
 * the same JUnit test: the planted bug fails it first and the fix makes it pass, and both runs are
 * uploaded and asserted against the database.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EvidenceFlowIT {
    private static DevCheckRuntimeHarness harness;
    private static ItHttpClient http;
    private static PostgresInspector db;

    private static String runTag;
    private static String projectId;
    private static String snapshotId;
    private static String threeStateRunId;
    private static Map<String, Object> threeStatePayload;
    private static JsonNode threeStateReports;
    private static String regressionRunId;

    @BeforeAll
    static void startEnvironment() {
        runTag = UUID.randomUUID().toString().substring(0, 8);
        Path repoRoot = repoRoot();
        harness = new DevCheckRuntimeHarness(
                repoRoot, 18280, 29991,
                Path.of(System.getProperty("java.io.tmpdir"), "devcheck-it-runtime-" + runTag));
        harness.ensurePostgresReady();
        harness.startWildFly(Map.of("devcheck.draft.disabled", "true"));
        http = new ItHttpClient(harness.baseUrl());
        db = new PostgresInspector(harness);
    }

    @AfterAll
    static void tearDownEnvironment() {
        if (http != null) {
            http.close();
        }
        if (harness != null) {
            Path runtimeDir = harness.runtimeDir();
            harness.close();
            deleteQuietly(runtimeDir);
        }
    }

    @Test
    @Order(1)
    void oneRealMavenRunProducesAllThreeVerdictsOverRestAndDatabase() throws Exception {
        JsonNode project = http.postJson("/api/projects", "/api/projects",
                Map.of("name", "DEV-005 evidence flow " + runTag), 201);
        projectId = project.path("projectId").asText();

        for (String acId : List.of("AC-PASS", "AC-FAIL", "AC-NONE", "AC-ERROR", "AC-SKIP")) {
            Map<String, Object> criterion = new LinkedHashMap<>();
            criterion.put("acId", acId);
            criterion.put("text", "criterion " + acId);
            criterion.put("expectedRevision", 0);
            criterion.put("selectedPaths", List.of());
            http.postJson(base() + "/criteria", "/api/projects/{projectId}/criteria", criterion, 201);
        }

        Path demo = copyDemoWithRegressionTests("three-state");
        snapshotId = uploadSnapshot(demo);

        int passMappingVersion = saveMapping("AC-PASS", "demo.PriceTest#rejectsNegative");
        int failMappingVersion = saveMapping("AC-FAIL", "demo.FailingTest#plantedRegression");
        assertEquals(1, passMappingVersion);
        assertEquals(1, failMappingVersion);

        MavenRunner.Result result = runMaven(demo, List.of(
                new Review.Ref("AC-PASS", 1, passMappingVersion),
                new Review.Ref("AC-FAIL", 1, failMappingVersion),
                new Review.Ref("AC-NONE", 1, 0),
                new Review.Ref("AC-ERROR", 1, saveMapping("AC-ERROR", "demo.FailingTest#unexpectedError")),
                new Review.Ref("AC-SKIP", 1, saveMapping("AC-SKIP", "demo.FailingTest#notRun"))));
        assertEquals("FINISHED", result.run().runStatus());
        assertEquals(1, result.run().exitCode(), "the planted failing test must make Maven exit non-zero");
        assertEquals(3, result.run().reports().size());

        threeStateRunId = result.run().runId();
        threeStatePayload = runPayload(result.run());
        threeStateReports = http.postJson(base() + "/runs", "/api/projects/{projectId}/runs",
                threeStatePayload, 201);

        assertEquals(5, threeStateReports.size());
        verifyEvidence("mixed", result.run(), threeStateReports);
        assertEquals("FAILED", threeStateReports.at("/3/status").asText());
        assertEquals("TEST_FAILED", threeStateReports.at("/3/reasonCodes/0").asText());
        assertEquals("NEEDS_EVIDENCE", threeStateReports.at("/4/status").asText());
        assertEquals("SKIPPED", threeStateReports.at("/4/reasonCodes/0").asText());
        JsonNode verified = threeStateReports.get(0);
        assertEquals("AC-PASS", verified.path("acId").asText());
        assertEquals("VERIFIED", verified.path("status").asText());
        assertEquals(passMappingVersion, verified.path("mappingVersion").asInt());
        assertFalse(verified.path("evidenceIds").isEmpty());
        assertTrue(verified.path("reasonCodes").isEmpty());
        assertTrue(verified.path("explanation").asText().contains("确定性判定"));

        JsonNode failed = threeStateReports.get(1);
        assertEquals("AC-FAIL", failed.path("acId").asText());
        assertEquals("FAILED", failed.path("status").asText());
        assertEquals("TEST_FAILED", failed.path("reasonCodes").get(0).asText());
        assertFalse(failed.path("evidenceIds").isEmpty());

        JsonNode missing = threeStateReports.get(2);
        assertEquals("AC-NONE", missing.path("acId").asText());
        assertEquals("NEEDS_EVIDENCE", missing.path("status").asText());
        assertEquals("NO_MAPPING", missing.path("reasonCodes").get(0).asText());
        assertEquals(0, missing.path("mappingVersion").asInt());

        // Persistence in real PostgreSQL: one run, one file-level + one exact-key row per testcase
        // (FailingTest, PriceTest, ZeroTest), and one immutable report per acceptance criterion.
        assertEquals(1, db.countRows("SELECT COUNT(*) FROM test_runs WHERE id = ?", threeStateRunId));
        assertEquals(8, db.countRows("SELECT COUNT(*) FROM test_evidences WHERE run_id = ?", threeStateRunId));
        assertEquals(5, db.countRows(
                "SELECT COUNT(*) FROM acceptance_reports WHERE run_id = ?", threeStateRunId));

        JsonNode queried = http.get(
                base() + "/acceptance-reports?runId=" + threeStateRunId,
                "/api/projects/{projectId}/acceptance-reports", 200);
        assertEquals(5, queried.size());

        // The XML was accepted exactly as the real Maven/Surefire plugin wrote it.
        assertTrue(result.run().reports().stream()
                .anyMatch(report -> report.path().endsWith("TEST-demo.FailingTest.xml")));
    }

    @Test
    @Order(2)
    void replayIsIdempotentAndConflictingReplayIsRejected() throws Exception {
        JsonNode replay = http.postJson(base() + "/runs", "/api/projects/{projectId}/runs",
                threeStatePayload, 201);
        assertEquals(threeStateReports.size(), replay.size());
        for (int i = 0; i < threeStateReports.size(); i++) {
            JsonNode original = threeStateReports.get(i);
            JsonNode replayed = replay.get(i);
            // Timestamp precision may differ after the database round trip; the deterministic
            // verdict, reasons and evidence identities must not change on replay.
            assertEquals(original.path("acId").asText(), replayed.path("acId").asText());
            assertEquals(original.path("status").asText(), replayed.path("status").asText());
            assertEquals(original.path("reasonCodes"), replayed.path("reasonCodes"));
            assertEquals(original.path("evidenceIds"), replayed.path("evidenceIds"));
        }
        assertEquals(1, db.countRows("SELECT COUNT(*) FROM test_runs WHERE id = ?", threeStateRunId));
        assertEquals(8, db.countRows("SELECT COUNT(*) FROM test_evidences WHERE run_id = ?", threeStateRunId));
        assertEquals(5, db.countRows(
                "SELECT COUNT(*) FROM acceptance_reports WHERE run_id = ?", threeStateRunId));

        Map<String, Object> conflicting = new LinkedHashMap<>(threeStatePayload);
        conflicting.put("exitCode", 0);
        JsonNode conflict = http.postJson(base() + "/runs", "/api/projects/{projectId}/runs",
                conflicting, 409);
        assertEquals("SNAPSHOT_CONFLICT", conflict.path("code").asText());
    }

    @Test
    @Order(3)
    void plantedRegressionFailsThenPassesWithTheSameTest() throws Exception {
        Map<String, Object> regressionCriterion = new LinkedHashMap<>();
        regressionCriterion.put("acId", "AC-REG");
        regressionCriterion.put("text", "negative prices are rejected");
        regressionCriterion.put("expectedRevision", 0);
        regressionCriterion.put("selectedPaths", List.of());
        http.postJson(base() + "/criteria", "/api/projects/{projectId}/criteria",
                regressionCriterion, 201);
        int mappingVersion = saveMapping("AC-REG", "demo.PriceTest#rejectsNegative");

        Path demo = copyDemoWithRegressionTests("regression", false);
        // Plant the bug: Price must now accept negative cents, so the unchanged regression test fails.
        write(demo, "src/main/java/demo/Price.java", """
                package demo;

                public record Price(int cents) {
                }
                """);
        snapshotId = uploadSnapshot(demo);
        MavenRunner.Result failing = runMaven(demo, List.of(new Review.Ref("AC-REG", 1, mappingVersion)));
        assertEquals("FINISHED", failing.run().runStatus());
        assertNotEquals(0, failing.run().exitCode());
        regressionRunId = failing.run().runId();
        JsonNode failedVerdict = http.postJson(base() + "/runs", "/api/projects/{projectId}/runs",
                runPayload(failing.run()), 201);
        assertEquals("FAILED", failedVerdict.get(0).path("status").asText());
        assertEquals("TEST_FAILED", failedVerdict.get(0).path("reasonCodes").get(0).asText());

        verifyEvidence("broken", failing.run(), failedVerdict);

        // Fix the bug; the same regression test now passes on a second real Maven run.
        write(demo, "src/main/java/demo/Price.java", """
                package demo;

                public record Price(int cents) {
                    public Price {
                        if (cents < 0) throw new IllegalArgumentException("Negative price");
                    }
                }
                """);
        snapshotId = uploadSnapshot(demo);
        MavenRunner.Result fixed = runMaven(demo, List.of(new Review.Ref("AC-REG", 1, mappingVersion)));
        assertEquals("FINISHED", fixed.run().runStatus());
        assertEquals(0, fixed.run().exitCode());
        assertNotEquals(failing.run().snapshotId(), fixed.run().snapshotId());
        assertNotEquals(failing.run().sourceHashBefore(), fixed.run().sourceHashBefore());
        assertEquals(failing.run().testSuiteHash(), fixed.run().testSuiteHash());
        String fixedRunId = fixed.run().runId();
        var stale = runPayload(failing.run());
        stale.put("runId","stale-" + runTag);
        assertEquals("SNAPSHOT_CONFLICT",http.postJson(base()+"/runs","/api/projects/{projectId}/runs",
                stale,409).path("code").asText());
        assertEquals(0,db.countRows("SELECT COUNT(*) FROM test_runs WHERE id = ?",stale.get("runId")));
        assertEquals(failedVerdict.at("/0/evidenceIds"),http.postJson(base()+"/runs",
                "/api/projects/{projectId}/runs",runPayload(failing.run()),201).at("/0/evidenceIds"));
        JsonNode verifiedVerdict = http.postJson(base() + "/runs", "/api/projects/{projectId}/runs",
                runPayload(fixed.run()), 201);
        assertEquals("VERIFIED", verifiedVerdict.get(0).path("status").asText());
        verifyEvidence("fixed", fixed.run(), verifiedVerdict);

        // Both real XML runs remain frozen history: the failed verdict is never overwritten.
        JsonNode failedHistory = http.get(
                base() + "/acceptance-reports?runId=" + regressionRunId,
                "/api/projects/{projectId}/acceptance-reports", 200);
        assertEquals("FAILED", failedHistory.get(0).path("status").asText());
        JsonNode fixedHistory = http.get(
                base() + "/acceptance-reports?runId=" + fixedRunId,
                "/api/projects/{projectId}/acceptance-reports", 200);
        assertEquals("VERIFIED", fixedHistory.get(0).path("status").asText());
        assertTrue(db.countRows("SELECT COUNT(*) FROM test_evidences WHERE run_id = ?", regressionRunId) >= 2);
        assertTrue(db.countRows("SELECT COUNT(*) FROM test_evidences WHERE run_id = ?", fixedRunId) >= 2);

        // No model was authorized for these uploads, yet every verdict carries deterministic text.
        assertTrue(fixedHistory.get(0).path("explanation").asText().contains("确定性判定"));
        assertEquals(1, db.countRows("SELECT COUNT(*) FROM test_runs WHERE id = ? AND project_id = ?",
                regressionRunId, projectId));
    }

    // ------------------------------------------------------------------ helpers

    private static String uploadSnapshot(Path demo) throws Exception {
        var workspace = new Workspace(demo);
        String path = "src/main/java/demo/Price.java";
        var files = workspace.snapshot(Workspace.Scope.SOURCE).files();
        var manifest = files.entrySet().stream().map(e -> Map.of("path",e.getKey(),"sha256",e.getValue())).toList();
        var chunk = Map.of("sourceId","chunk-price","path",path,"startLine",1,"text",Files.readString(demo.resolve(path)));
        return http.postJson(base()+"/snapshots","/api/projects/{projectId}/snapshots",
                Map.of("manifest",manifest,"chunks",List.of(chunk)),201).path("snapshotId").asText();
    }

    private static void verifyEvidence(String phase, MavenRunner.Run run, JsonNode reports) throws Exception {
        // Compare original XML in memory. Never print system properties or full XML to CI logs.
        for (var file : run.reports()) {
            assertEquals(1,db.countRows("SELECT COUNT(*) FROM test_evidences WHERE run_id=? "
                    + "AND relative_report_path=? AND report_hash=? AND testcase_key IS NULL AND raw_xml=?",
                    run.runId(),file.path(),file.sha256(),file.xml()));
            System.out.printf("DEV005-FILE %s %s %s%n", phase, file.path(), file.sha256());
        }
        System.out.printf("DEV005-RUN %s %s %s %s %s %d%n", phase, run.runId(), run.snapshotId(),
                run.sourceHashBefore(),run.testSuiteHash(),run.exitCode());
        var expected = Map.of("AC-PASS","demo.PriceTest#rejectsNegative", "AC-REG","demo.PriceTest#rejectsNegative",
                "AC-FAIL","demo.FailingTest#plantedRegression", "AC-ERROR","demo.FailingTest#unexpectedError",
                "AC-SKIP","demo.FailingTest#notRun");
        for (var result : reports) {
            String ac = result.path("acId").asText();
            String key = expected.get(ac);
            int version = key==null ? 0 : 1;
            assertEquals(run.runId(),result.path("runId").asText());
            assertEquals(run.snapshotId(),result.path("snapshotId").asText());
            assertEquals(version,result.path("mappingVersion").asInt(-1));
            assertEquals(version,result.path("evidenceIds").size());
            assertEquals(1,db.countRows("SELECT COUNT(*) FROM acceptance_reports WHERE run_id=? "
                    + "AND ac_id=? AND mapping_version=? AND deterministic_status=?",
                    run.runId(),ac,version,result.path("status").asText()));
            if (key!=null) {
                assertEquals(1,db.countRows("SELECT COUNT(*) FROM test_evidences WHERE id=? AND run_id=? AND testcase_key=?",
                        result.at("/evidenceIds/0").asText(),run.runId(),key));
            }
            System.out.printf("DEV005-AC %s %s %d %s %s %s %s%n",phase,ac,version,key,
                    result.path("status").asText(),result.path("evidenceIds"),result.path("reasonCodes"));
        }
    }

    private static String base() {
        return "/api/projects/" + projectId;
    }

    private static int saveMapping(String acId, String... keys) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("acId", acId);
        body.put("revision", 1);
        body.put("requiredTestcaseKeys", List.of(keys));
        body.put("reviewer", "evidence-flow-it");
        JsonNode saved = http.postJson(base() + "/mappings",
                "/api/projects/{projectId}/mappings", body, 201);
        return saved.path("mappingVersion").asInt();
    }

    private static MavenRunner.Result runMaven(Path demo, List<Review.Ref> refs) throws Exception {
        Workspace workspace = new Workspace(demo);
        String testPath = "src/test/java/demo/PriceTest.java";
        String code = Files.readString(demo.resolve(testPath));
        Review.Context context = new Review.Context(projectId, snapshotId,
                workspace.snapshot(Workspace.Scope.SOURCE).hash(), refs);
        Review review = new Review(workspace, Review.Action.RUN, context,
                new Review.Draft(testPath, code, ContentHashes.utf8(code)));
        return new MavenRunner().runApprovedTest(review.approve(false), context, () -> false);
    }

    private static Map<String, Object> runPayload(MavenRunner.Run run) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", run.runId());
        body.put("snapshotId", run.snapshotId());
        body.put("testSuiteHash", run.testSuiteHash());
        body.put("sourceHashBefore", run.sourceHashBefore());
        body.put("sourceHashAfter", run.sourceHashAfter());
        body.put("testHashBefore", run.testHashBefore());
        body.put("testHashAfter", run.testHashAfter());
        body.put("complete", run.complete());
        body.put("exitCode", run.exitCode());
        body.put("runStatus", run.runStatus());
        List<Map<String, Object>> criteria = new ArrayList<>();
        for (Review.Ref ref : run.criteria()) {
            Map<String, Object> criterion = new LinkedHashMap<>();
            criterion.put("acId", ref.acId());
            criterion.put("revision", ref.revision());
            criterion.put("mappingVersion", ref.mappingVersion());
            criteria.add(criterion);
        }
        body.put("criteria", criteria);
        List<Map<String, Object>> reports = new ArrayList<>();
        for (MavenRunner.Report report : run.reports()) {
            reports.add(Map.of("path", report.path(), "sha256", report.sha256(), "xml", report.xml()));
        }
        body.put("reports", reports);
        body.put("startedAt", run.startedAt());
        body.put("endedAt", run.endedAt());
        return body;
    }

    private static Path copyDemoWithRegressionTests(String label) throws IOException {
        return copyDemoWithRegressionTests(label, true);
    }

    private static Path copyDemoWithRegressionTests(String label, boolean includeFailingTest)
            throws IOException {
        Path source = repoRoot().resolve("demo");
        Path dest = repoRoot().resolve("devcheck-it/target/it-demo-" + label + "-" + runTag);
        deleteQuietly(dest);
        Files.createDirectories(dest);
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path path : walk.toList()) {
                if (path.equals(source)) {
                    continue;
                }
                Path relative = source.relativize(path);
                if (relative.startsWith("target") || relative.startsWith(".git")) {
                    continue;
                }
                Path target = dest.resolve(relative.toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        write(dest, "src/test/java/demo/PriceTest.java", """
                package demo;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertThrows;

                class PriceTest {
                    @Test void rejectsNegative() {
                        assertThrows(IllegalArgumentException.class, () -> new Price(-1));
                    }
                }
                """);
        if (includeFailingTest) {
            write(dest, "src/test/java/demo/FailingTest.java", """
                    package demo;

                    import org.junit.jupiter.api.Test;
                    import static org.junit.jupiter.api.Assertions.fail;

                    class FailingTest {
                        @Test void plantedRegression() {
                            fail("planted regression for the DEV-005 evidence flow");
                        }
                        @Test void unexpectedError() { throw new IllegalStateException("demo error"); }
                        @Test @org.junit.jupiter.api.Disabled("demo skip") void notRun() {}
                    }
                    """);
        }
        return dest;
    }

    private static void write(Path root, String relative, String content) throws IOException {
        Path target = root.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content);
    }

    private static Path repoRoot() {
        return Path.of(System.getProperty("devcheck.it.repo.root", "..")).toAbsolutePath().normalize();
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (Exception ignored) {
            // temporary demo copies are re-created on every run
        }
    }
}
