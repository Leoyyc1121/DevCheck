package edu.devcheck.server;

import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.server.dto.ApiDtos.AcceptanceReportDto;
import edu.devcheck.server.dto.ApiDtos.CriterionInputDto;
import edu.devcheck.server.dto.ApiDtos.CriterionRefDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.ProjectInputDto;
import edu.devcheck.server.dto.ApiDtos.ReportFileDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotInputDto;
import edu.devcheck.server.dto.ApiDtos.SourceFileDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.support.DevCheckApiException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * DEV-005 server-level evidence flow on the real deterministic evaluator (H2 in PostgreSQL mode):
 * upload-driven re-evaluation, persistence, idempotency, rejection and explanation fallback.
 */
class RunEvidenceFlowTest {
    private static final String HASH = "a".repeat(64);
    private static final String SOURCE = ContentHashes.manifest(
            java.util.Map.of("src/main/java/demo/Price.java", HASH));

    // ------------------------------------------------------------------ fixtures

    private record Seed(String projectId, String snapshotId) {
    }

    private static Seed seedProject(TestServerStack stack) {
        ProjectDto project = stack.projectRepository.createProject(new ProjectInputDto("Evidence Flow"));
        for (String acId : List.of("AC-PASS", "AC-FAIL", "AC-NONE")) {
            stack.projectRepository.saveCriterion(project.projectId(),
                    new CriterionInputDto(acId, "criterion " + acId, 0, List.of()));
        }
        SnapshotDto snapshot = stack.projectRepository.createSnapshot(project.projectId(),
                new SnapshotInputDto(List.of(new SourceFileDto("src/main/java/demo/Price.java", HASH)), List.of()),
                null);
        return new Seed(project.projectId(), snapshot.snapshotId());
    }

    private static String reportXml(String timestamp, String... testcases) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<testsuite name=\"demo.PriceTest\" tests=\"" + testcases.length + "\""
                + (timestamp == null ? "" : " timestamp=\"" + timestamp + "\"") + ">\n"
                + String.join("\n", testcases) + "\n</testsuite>";
    }

    private static String pass(String name) {
        return "<testcase name=\"" + name + "\" classname=\"demo.PriceTest\"/>";
    }

    private static String failure(String name) {
        return "<testcase name=\"" + name + "\" classname=\"demo.PriceTest\"><failure message=\"boom\"/></testcase>";
    }

    private static TestRunDto run(String runId, String snapshotId, int exitCode, boolean complete,
                                  List<CriterionRefDto> refs, Instant startedAt, Instant endedAt,
                                  List<ReportFileDto> reports) {
        return new TestRunDto(runId, snapshotId, HASH, SOURCE, SOURCE, HASH, HASH,
                complete, exitCode, complete ? "FINISHED" : "INCOMPLETE",
                refs, reports, startedAt, endedAt);
    }

    private static ReportFileDto report(String path, String xml) {
        return new ReportFileDto(path, ContentHashes.utf8(xml), xml);
    }

    private static List<CriterionRefDto> refs(String... acIds) {
        return java.util.Arrays.stream(acIds).map(acId -> new CriterionRefDto(acId, 1)).toList();
    }

    @Test
    void matchingBeforeAfterCannotDisguiseAnUnrelatedSourceManifest() {
        try (var stack = TestServerStack.create("manifest_" + UUID.randomUUID())) {
            var seed = seedProject(stack);
            var forged = new TestRunDto("wrong-source", seed.snapshotId(), HASH, HASH, HASH, HASH, HASH,
                    true, 0, "FINISHED", refs("AC-PASS"), List.of(report(
                    "target/surefire-reports/TEST-P.xml", reportXml(null,pass("ok")))));
            assertEquals(409, assertThrows(DevCheckApiException.class, () ->
                    stack.testRunRepository.submitRun(seed.projectId(), forged)).httpStatus());
            assertTrue(stack.testRunRepository.findRunById("wrong-source").isEmpty());
        }
    }

    @Test
    void historyReplaysButNewSubmissionsRequireCurrentCriterionAndSnapshot() {
        try (var stack = TestServerStack.create("version_" + UUID.randomUUID())) {
            var seed = seedProject(stack);
            var project = seed.projectId();
            var reports = List.of(report("target/surefire-reports/TEST-P.xml",reportXml(null,pass("ok"))));
            var original = run("saved",seed.snapshotId(),0,true,refs("AC-PASS"),null,null,reports);
            var saved = stack.testRunRepository.submitRun(project,original);
            stack.projectRepository.saveCriterion(project,new CriterionInputDto("AC-PASS","new",1,List.of()));
            assertEquals(409,assertThrows(DevCheckApiException.class, () -> stack.testRunRepository.submitRun(
                    project,run("old-ac",seed.snapshotId(),0,true,refs("AC-PASS"),null,null,reports))).httpStatus());
            stack.projectRepository.createSnapshot(project,new SnapshotInputDto(
                    List.of(new SourceFileDto("src/main/java/demo/Price.java","b".repeat(64))),List.of()),null);
            assertEquals(409,assertThrows(DevCheckApiException.class, () -> stack.testRunRepository.submitRun(
                    project,run("old-snapshot",seed.snapshotId(),0,true,refs("AC-FAIL"),null,null,reports))).httpStatus());
            assertEquals(saved,stack.testRunRepository.submitRun(project,original));
        }
    }

    @Test
    void concurrentMappingEditWhileParsingRejectsTheStaleResult() {
        try (var stack = TestServerStack.create("during_" + UUID.randomUUID())) {
            var seed = seedProject(stack);
            var current = stack.handlerRegistry.runEvaluationHandler().orElseThrow();
            stack.handlerRegistry.registerRunEvaluationHandler(input -> {
                var output = current.evaluate(input);
                stack.projectRepository.saveMapping(seed.projectId(),
                        new MappingDto("AC-PASS",1,List.of("demo.PriceTest#ok"),"reviewer"));
                return output;
            });
            var input = run("edited",seed.snapshotId(),0,true,refs("AC-PASS"),null,null,
                    List.of(report("target/surefire-reports/TEST-P.xml",reportXml(null,pass("ok")))));
            assertEquals(409,assertThrows(DevCheckApiException.class, () ->
                    stack.testRunRepository.submitRun(seed.projectId(),input)).httpStatus());
            assertTrue(stack.testRunRepository.findRunById("edited").isEmpty());
            assertTrue(stack.testRunRepository.findEvidencesByRunId("edited").isEmpty());
        }
    }

    @Test
    void failureDuringReportPersistenceRollsBackRunAndEvidenceBeforeExplanation() {
        try (var stack = TestServerStack.create("rollback_" + UUID.randomUUID())) {
            var seed = seedProject(stack);
            var current = stack.handlerRegistry.runEvaluationHandler().orElseThrow();
            stack.handlerRegistry.registerRunEvaluationHandler(input -> {
                var output = current.evaluate(input);
                // Force the unique (project, run, AC, revision) constraint after evidence inserts.
                var same = output.reports().getFirst();
                return new edu.devcheck.server.spi.RunEvaluationHandler.Output(
                        output.evidences(), List.of(same, same));
            });
            var input = run("rollback",seed.snapshotId(),0,true,refs("AC-PASS"),null,null,
                    List.of(report("target/surefire-reports/TEST-P.xml",reportXml(null,pass("ok")))));
            var calls = new AtomicInteger();
            assertThrows(RuntimeException.class, () -> stack.testRunRepository.submitRun(
                    seed.projectId(),input,facts -> { calls.incrementAndGet(); return null; }));
            assertEquals(0,calls.get());
            assertTrue(stack.testRunRepository.findRunById("rollback").isEmpty());
            assertTrue(stack.testRunRepository.findEvidencesByRunId("rollback").isEmpty());
            assertTrue(stack.acceptanceReportRepository.findByFilters(
                    seed.projectId(),"rollback",null,null,null).isEmpty());
        }
    }

    // ------------------------------------------------------------------ tests

    @Test
    void oneRunYieldsAllThreeVerdictsAndPersistsTraceableEvidence() {
        try (TestServerStack stack = TestServerStack.create("evidence_" + UUID.randomUUID())) {
            Seed seed = seedProject(stack);
            stack.projectRepository.saveMapping(seed.projectId(),
                    new MappingDto("AC-PASS", 1, List.of("demo.PriceTest#ok"), "reviewer"));
            stack.projectRepository.saveMapping(seed.projectId(),
                    new MappingDto("AC-FAIL", 1, List.of("demo.PriceTest#bad"), "reviewer"));
            String xml = reportXml(null, pass("ok"), failure("bad"));
            List<AcceptanceReportDto> reports = stack.testRunRepository.submitRun(seed.projectId(),
                    run("run-3state", seed.snapshotId(), 1, true,
                            refs("AC-PASS", "AC-FAIL", "AC-NONE"), null, null,
                            List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml))));

            assertEquals(3, reports.size());
            AcceptanceReportDto verified = byAc(reports, "AC-PASS");
            assertEquals("VERIFIED", verified.status());
            assertTrue(verified.reasonCodes().isEmpty());
            assertEquals(1, verified.mappingVersion());
            AcceptanceReportDto failed = byAc(reports, "AC-FAIL");
            assertEquals("FAILED", failed.status());
            assertEquals("TEST_FAILED", failed.reasonCodes().get(0));
            AcceptanceReportDto none = byAc(reports, "AC-NONE");
            assertEquals("NEEDS_EVIDENCE", none.status());
            assertEquals(List.of("NO_MAPPING"), none.reasonCodes());
            assertTrue(none.evidenceIds().isEmpty());

            // Persisted evidence: one file-level row plus one exact-key row per testcase.
            var evidence = stack.testRunRepository.findEvidencesByRunId("run-3state");
            assertEquals(3, evidence.size());
            var testcaseRows = evidence.stream().filter(e -> e.getTestcaseKey() != null).toList();
            assertEquals(2, testcaseRows.size());
            assertTrue(testcaseRows.stream().anyMatch(e -> "demo.PriceTest#ok".equals(e.getTestcaseKey())));
            assertTrue(testcaseRows.stream().anyMatch(e -> "demo.PriceTest#bad".equals(e.getTestcaseKey())));
            assertTrue(evidence.stream().allMatch(e -> e.getRawXml() != null && !e.getRawXml().isBlank()));
            assertTrue(evidence.stream().anyMatch(e -> e.getRawXml().contains("<testsuite")));

            // The verified AC points at the exact testcase evidence row, not the file row.
            String okEvidenceId = testcaseRows.stream()
                    .filter(e -> "demo.PriceTest#ok".equals(e.getTestcaseKey()))
                    .findFirst().orElseThrow().getId();
            assertEquals(List.of(okEvidenceId), verified.evidenceIds());

            // All three reports are queryable from the database with their frozen verdict.
            assertEquals(3, stack.acceptanceReportRepository
                    .findByFilters(seed.projectId(), "run-3state", null, null, null).size());
        }
    }

    @Test
    void replayPreservesRequestOrderEvenWhenAllDatabaseTimestampsTie() {
        try (var stack = TestServerStack.create("replay_order_" + UUID.randomUUID())) {
            var seed = seedProject(stack);
            var request = run("run-order", seed.snapshotId(), 0, true,
                    refs("AC-PASS", "AC-NONE", "AC-FAIL"), null, null,
                    List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", reportXml(null, pass("ok")))));
            var first = stack.testRunRepository.submitRun(seed.projectId(), request);
            assertEquals(List.of("AC-PASS", "AC-NONE", "AC-FAIL"),
                    first.stream().map(AcceptanceReportDto::acId).toList());
            int changed = stack.txRunner.inNewTx(em -> em.createQuery(
                    "UPDATE AcceptanceReportEntity r SET r.createdAt = :stamp WHERE r.runId = :rid")
                    .setParameter("stamp", Instant.parse("2026-01-01T00:00:00Z"))
                    .setParameter("rid", request.runId()).executeUpdate());
            assertEquals(3, changed);
            assertEquals(first, stack.testRunRepository.submitRun(seed.projectId(), request));
        }
    }

    @Test
    void replayIsIdempotentAndConflictingReplayIs409() {
        try (TestServerStack stack = TestServerStack.create("evidence_idem_" + UUID.randomUUID())) {
            Seed seed = seedProject(stack);
            stack.projectRepository.saveMapping(seed.projectId(),
                    new MappingDto("AC-PASS", 1, List.of("demo.PriceTest#ok"), "reviewer"));
            String xml = reportXml(null, pass("ok"));
            TestRunDto original = run("run-idem", seed.snapshotId(), 0, true,
                    refs("AC-PASS"), null, null,
                    List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml)));

            List<AcceptanceReportDto> first = stack.testRunRepository.submitRun(seed.projectId(), original);
            List<AcceptanceReportDto> replay = stack.testRunRepository.submitRun(seed.projectId(), original);
            assertEquals(first, replay);
            assertEquals(2, stack.testRunRepository.findEvidencesByRunId("run-idem").size(),
                    "replay must not duplicate evidence rows");

            TestRunDto conflicting = run("run-idem", seed.snapshotId(), 1, true,
                    refs("AC-PASS"), null, null,
                    List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml)));
            DevCheckApiException conflict = assertThrows(DevCheckApiException.class,
                    () -> stack.testRunRepository.submitRun(seed.projectId(), conflicting));
            assertEquals(409, conflict.httpStatus());
            assertEquals("SNAPSHOT_CONFLICT", conflict.code());
        }
    }

    @Test
    void rejectedUploadPersistsNoRunEvidenceOrVerdict() {
        try (TestServerStack stack = TestServerStack.create("evidence_reject_" + UUID.randomUUID())) {
            Seed seed = seedProject(stack);
            String xml = reportXml(null, pass("ok"));
            ReportFileDto tampered = new ReportFileDto(
                    "target/surefire-reports/TEST-demo.PriceTest.xml", HASH, xml);

            DevCheckApiException rejected = assertThrows(DevCheckApiException.class,
                    () -> stack.testRunRepository.submitRun(seed.projectId(),
                            run("run-bad", seed.snapshotId(), 0, true, refs("AC-PASS"),
                                    null, null, List.of(tampered))));
            assertEquals(400, rejected.httpStatus());
            assertEquals("INVALID_INPUT", rejected.code());
            assertTrue(rejected.getMessage().contains("REPORT_HASH_MISMATCH"));

            assertTrue(stack.testRunRepository.findRunById("run-bad").isEmpty());
            assertTrue(stack.testRunRepository.findEvidencesByRunId("run-bad").isEmpty());
            assertTrue(stack.acceptanceReportRepository
                    .findByFilters(seed.projectId(), "run-bad", null, null, null).isEmpty());
        }
    }

    @Test
    void modelExplanationFailuresNeverChangeTheCommittedVerdict() {
        try (TestServerStack stack = TestServerStack.create("evidence_explain_" + UUID.randomUUID())) {
            Seed seed = seedProject(stack);
            stack.projectRepository.saveMapping(seed.projectId(),
                    new MappingDto("AC-FAIL", 1, List.of("demo.PriceTest#bad"), "reviewer"));
            String xml = reportXml(null, failure("bad"));
            AtomicInteger calls = new AtomicInteger();
            stack.handlerRegistry.registerEvidenceExplanation(facts -> {
                calls.incrementAndGet();
                throw new IllegalStateException("provider unavailable");
            });

            List<AcceptanceReportDto> reports = stack.testRunRepository.submitRun(seed.projectId(),
                    run("run-explain-1", seed.snapshotId(), 1, true, refs("AC-FAIL"),
                            null, null, List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml))));
            assertEquals("FAILED", reports.get(0).status());
            assertTrue(reports.get(0).explanation().contains("确定性判定"));
            assertEquals(1, calls.get());

            stack.handlerRegistry.registerEvidenceExplanation(facts ->
                    new edu.devcheck.contracts.EvidenceExplanation.Explanation("Unknown evidence", List.of("foreign")));
            List<AcceptanceReportDto> rejected = stack.testRunRepository.submitRun(seed.projectId(),
                    run("run-explain-2", seed.snapshotId(), 1, true, refs("AC-FAIL"),
                            null, null, List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml))));
            assertEquals("FAILED", rejected.get(0).status());
            assertFalse(rejected.get(0).explanation().contains("Unknown evidence"));

            stack.handlerRegistry.registerEvidenceExplanation(facts ->
                    new edu.devcheck.contracts.EvidenceExplanation.Explanation(
                            "Mapped test failed.", facts.evidenceIds()));
            List<AcceptanceReportDto> enriched = stack.testRunRepository.submitRun(seed.projectId(),
                    run("run-explain-3", seed.snapshotId(), 1, true, refs("AC-FAIL"),
                            null, null, List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml))));
            assertEquals("FAILED", enriched.get(0).status());
            assertEquals(reports.get(0).explanation() + "\n模型说明 · Mapped test failed.",
                enriched.get(0).explanation());
            assertNull(enriched.getFirst().modelAnalysis());
            stack.handlerRegistry.registerEvidenceExplanation(facts -> {
                assertEquals("criterion AC-FAIL", facts.requirement());
                assertEquals(1, facts.observations().size());
                var observation = facts.observations().getFirst();
                assertEquals("bad", observation.method());
                assertEquals("FAILURE", observation.outcome());
                assertFalse(observation.diagnostic().contains("boom"));
                return new edu.devcheck.contracts.EvidenceExplanation.Explanation(
                        "检查边界条件。\n建议 · 核对临界值再运行。", facts.evidenceIds());
            });
            var submission = run("run-explain-4", seed.snapshotId(), 1, true, refs("AC-FAIL"),
                    null, null, List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml)));
            var contextual = stack.testRunRepository.submitRun(seed.projectId(), submission).getFirst();
            assertEquals("FAILED", contextual.status());
            assertEquals("检查边界条件。", contextual.modelAnalysis().analysis());
            assertEquals("核对临界值再运行。", contextual.modelAnalysis().nextStep());
            stack.handlerRegistry.registerEvidenceExplanation(facts -> fail("Replay invoked a provider"));
            assertEquals(contextual.modelAnalysis(),
                    stack.testRunRepository.submitRun(seed.projectId(),submission).getFirst().modelAnalysis());
        }
    }

    @Test
    void leftoverXmlFromAnEarlierRunIsStaleEvidence() {
        try (TestServerStack stack = TestServerStack.create("evidence_stale_" + UUID.randomUUID())) {
            Seed seed = seedProject(stack);
            stack.projectRepository.saveMapping(seed.projectId(),
                    new MappingDto("AC-PASS", 1, List.of("demo.PriceTest#ok"), "reviewer"));
            String xml = reportXml("2020-01-01T10:00:00", pass("ok"));
            Instant started = Instant.now().minusSeconds(60);
            List<AcceptanceReportDto> reports = stack.testRunRepository.submitRun(seed.projectId(),
                    run("run-stale", seed.snapshotId(), 0, true, refs("AC-PASS"), started, Instant.now(),
                            List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml))));

            assertEquals("NEEDS_EVIDENCE", reports.get(0).status());
            assertTrue(reports.get(0).reasonCodes().contains("STALE"));
        }
    }

    @Test
    void duplicateKeysAcrossReportsAreAmbiguous() {
        try (TestServerStack stack = TestServerStack.create("evidence_dup_" + UUID.randomUUID())) {
            Seed seed = seedProject(stack);
            stack.projectRepository.saveMapping(seed.projectId(),
                    new MappingDto("AC-PASS", 1, List.of("demo.PriceTest#ok"), "reviewer"));
            String passing = reportXml(null, pass("ok"));
            String failing = reportXml(null, failure("ok"));
            List<AcceptanceReportDto> reports = stack.testRunRepository.submitRun(seed.projectId(),
                    run("run-dup", seed.snapshotId(), 1, true, refs("AC-PASS"), null, null,
                            List.of(report("target/surefire-reports/TEST-a.xml", passing),
                                    report("target/surefire-reports/TEST-b.xml", failing))));

            assertEquals("NEEDS_EVIDENCE", reports.get(0).status());
            assertTrue(reports.get(0).reasonCodes().contains("DUPLICATE_KEY"));
        }
    }

    @Test
    void incompleteRunWithResidualFailureIsNotFailed() {
        try (TestServerStack stack = TestServerStack.create("evidence_incomplete_" + UUID.randomUUID())) {
            Seed seed = seedProject(stack);
            stack.projectRepository.saveMapping(seed.projectId(),
                    new MappingDto("AC-FAIL", 1, List.of("demo.PriceTest#bad"), "reviewer"));
            String xml = reportXml(null, failure("bad"));
            List<AcceptanceReportDto> reports = stack.testRunRepository.submitRun(seed.projectId(),
                    run("run-incomplete", seed.snapshotId(), 1, false, refs("AC-FAIL"), null, null,
                            List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", xml))));

            assertEquals("NEEDS_EVIDENCE", reports.get(0).status());
            assertEquals(List.of("INCOMPLETE_RUN"), reports.get(0).reasonCodes());
        }
    }

    private static AcceptanceReportDto byAc(List<AcceptanceReportDto> reports, String acId) {
        return reports.stream().filter(r -> r.acId().equals(acId)).findFirst().orElseThrow();
    }
}
