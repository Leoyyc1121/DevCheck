package edu.devcheck.core;

import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.contracts.DevCheckStates.AcceptanceStatus;
import edu.devcheck.core.EvidenceEngine.CriterionRef;
import edu.devcheck.core.EvidenceEngine.EvaluatedCriterion;
import edu.devcheck.core.EvidenceEngine.EvidenceItem;
import edu.devcheck.core.EvidenceEngine.Input;
import edu.devcheck.core.EvidenceEngine.MappingRef;
import edu.devcheck.core.EvidenceEngine.ReportFile;
import edu.devcheck.core.EvidenceEngine.Result;
import edu.devcheck.core.EvidenceEngine.RunInfo;
import edu.devcheck.core.SurefireParser.ReportRejectedException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceEngineTest {
    private static final Instant START = Instant.parse("2026-12-13T05:49:10Z");
    private static final Instant END = Instant.parse("2026-12-13T05:49:23Z");
    private static final String HASH = "a".repeat(64);

    private final EvidenceEngine engine = new EvidenceEngine();

    // ------------------------------------------------------------------ fixtures

    @Test void describesOnlyBoundFailuresAndWithholdsArbitraryMessages() {
        var xml = report("target/surefire-reports/TEST-demo.PriceTest.xml",
                "<testcase classname='demo.PriceTest' name='limit'><failure message='expected: &lt;false&gt; but was: &lt;true&gt;'>at org.junit.jupiter.api.AssertionFailureBuilder.build(AssertionFailureBuilder.java:151)\nat demo.PriceTest.limit(PriceTest.java:18)</failure></testcase>",
                "<testcase classname='demo.PriceTest' name='oops'><error type='java.lang.IllegalStateException' message='private-data'/></testcase>",
                "<testcase classname='demo.PriceTest' name='omit'><failure message='other secret'/></testcase>");
        var ac = only(evaluate(run(), List.of(new CriterionRef("A",1)),
                List.of(mapping("A",1,"demo.PriceTest#limit","demo.PriceTest#oops","demo.PriceTest#absent")),List.of(xml)));
        assertEquals("FAILED", ac.status().name());
        for (String s : List.of("demo.PriceTest#limit","预期为 false，实际为 true","PriceTest.java:18",
                "IllegalStateException","absent")) assertTrue(ac.explanation().contains(s), ac.explanation());
        for (String s : List.of("private-data","omit","secret")) assertFalse(ac.explanation().contains(s));
    }

    private static RunInfo run() {
        return run(true, 0, "FINISHED");
    }

    private static RunInfo run(boolean complete, int exitCode, String runStatus) {
        return new RunInfo("run-1", "snapshot-1", HASH, HASH, HASH, HASH, HASH,
                complete, exitCode, runStatus, START, END);
    }

    private static ReportFile report(String path, String... testcases) {
        String xml = reportXml(null, testcases);
        return new ReportFile(path, ContentHashes.utf8(xml), xml);
    }

    private static ReportFile reportWithTimestamp(String timestamp, String... testcases) {
        String xml = reportXml(timestamp, testcases);
        return new ReportFile("target/surefire-reports/TEST-demo.PriceTest.xml",
                ContentHashes.utf8(xml), xml);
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

    private static String skipped(String name) {
        return "<testcase name=\"" + name + "\" classname=\"demo.PriceTest\"><skipped/></testcase>";
    }

    private static MappingRef mapping(String acId, int revision, String... keys) {
        return new MappingRef(acId, revision, List.of(keys), 1);
    }

    private static Result evaluate(RunInfo run, List<CriterionRef> criteria,
                                   List<MappingRef> mappings, List<ReportFile> reports) {
        return new EvidenceEngine().evaluate(new Input(run, criteria, mappings, reports));
    }

    private static EvaluatedCriterion only(Result result) {
        assertEquals(1, result.criteria().size());
        return result.criteria().get(0);
    }

    @Test
    void approvedSuiteMustMatchEvenWhenTheBeforeAndAfterHashesAgree() {
        var unapproved = new RunInfo("run-1","snapshot-1","b".repeat(64),HASH,HASH,HASH,HASH,
                true,0,"FINISHED",START,END);
        var verdict = only(evaluate(unapproved, List.of(new CriterionRef("AC-1",1)),
                List.of(mapping("AC-1",1,"demo.PriceTest#ok")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",pass("ok")))));
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, verdict.status());
        assertTrue(verdict.reasonCodes().contains("SNAPSHOT_CHANGED"));
    }

    @Test
    void reportFromThePreviousMinuteIsNotCurrent() {
        var result = evaluate(run(),List.of(new CriterionRef("AC-1",1)),
                List.of(mapping("AC-1",1,"demo.PriceTest#ok")),
                List.of(reportWithTimestamp(START.minusSeconds(60).toString(),pass("ok"))));
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE,only(result).status());
        assertTrue(only(result).reasonCodes().contains("STALE"));
    }

    @Test
    void futureSuiteCannotUseAnotherSuitesTimestampAndDuplicatePathsAreRejected() {
        var refs = List.of(new CriterionRef("AC-1",1));
        var mappings = List.of(mapping("AC-1",1,"demo.PriceTest#ok"));
        String xml = "<testsuites><testsuite timestamp='" + START + "'/>"
                + "<testsuite timestamp='" + END.plusSeconds(40) + "'>" + pass("ok") + "</testsuite></testsuites>";
        var file = new ReportFile("target/surefire-reports/TEST-X.xml",ContentHashes.utf8(xml),xml);
        assertEquals(List.of("STALE"),only(evaluate(run(),refs,mappings,List.of(file))).reasonCodes());
        assertThrows(SurefireParser.ReportRejectedException.class, () ->
                evaluate(run(),refs,mappings,List.of(file,file)));
    }

    // ------------------------------------------------------------------ verdicts

    @Test
    void verifiedOnlyWhenEveryRequiredKeyUniquelyPasses() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative", "demo.PriceTest#rejectsNull")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",
                        pass("rejectsNegative"), pass("rejectsNull"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.VERIFIED, ac.status());
        assertTrue(ac.reasonCodes().isEmpty());
        assertEquals(2, ac.evidenceIds().size());
        assertFalse(ac.explanation().isBlank());
    }

    @Test
    void unmappedFailureDoesNotOverturnAPassingAc() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",
                        pass("rejectsNegative"), failure("unrelatedControl"))));

        assertEquals(AcceptanceStatus.VERIFIED, only(result).status());
    }

    @Test
    void nonZeroExitCodeAloneDoesNotFailAnAc() {
        Result result = evaluate(run(true, 1, "FINISHED"),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",
                        pass("rejectsNegative"), failure("unrelatedControl"))));

        assertEquals(AcceptanceStatus.VERIFIED, only(result).status());
    }

    @Test
    void failureInRequiredKeyWinsEvenWithMissingCompanions() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1,
                        "demo.PriceTest#rejectsNegative", "demo.PriceTest#acceptsZero", "demo.PriceTest#neverRan")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",
                        pass("rejectsNegative"), failure("acceptsZero"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.FAILED, ac.status());
        assertEquals("TEST_FAILED", ac.reasonCodes().get(0));
        assertTrue(ac.reasonCodes().contains("MISSING_TEST"));
    }

    @Test
    void duplicateKeysAreAmbiguousEvenWhenOneCopyFails() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(
                        report("target/surefire-reports/TEST-demo.PriceTest-a.xml", pass("rejectsNegative")),
                        report("target/surefire-reports/TEST-demo.PriceTest-b.xml", failure("rejectsNegative"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertEquals(List.of("DUPLICATE_KEY"), ac.reasonCodes());
    }

    @Test
    void onlySkippedIsMissingEvidenceNotSuccess() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", skipped("rejectsNegative"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertEquals(List.of("SKIPPED"), ac.reasonCodes());
    }

    @Test
    void similarTestNamesDoNotSatisfyTheMapping() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",
                        pass("rejectsNegative2"), pass("rejectsNegative"))));

        // exact name exists once -> verified; now map to a name that only exists as a variant
        assertEquals(AcceptanceStatus.VERIFIED, only(result).status());

        Result variantOnly = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegativePrices")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",
                        pass("rejectsNegative"), pass("rejectsNegative2"))));
        EvaluatedCriterion ac = only(variantOnly);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertEquals(List.of("MISSING_TEST"), ac.reasonCodes());
    }

    @Test
    void parameterizedNamesMatchVerbatim() {
        String parametrized = "<testcase name=\"adds(int, int)[1]\" classname=\"demo.AddTest\"/>";
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<testsuite name=\"demo.AddTest\" tests=\"1\">" + parametrized + "</testsuite>";
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(new MappingRef("AC-1", 1, List.of("demo.AddTest#adds(int, int)[1]"), 1)),
                List.of(new ReportFile("target/surefire-reports/TEST-demo.AddTest.xml",
                        ContentHashes.utf8(xml), xml)));

        assertEquals(AcceptanceStatus.VERIFIED, only(result).status());
    }

    @Test
    void unmappedAcIsNeedsEvidenceWithNoMapping() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", pass("rejectsNegative"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertEquals(List.of("NO_MAPPING"), ac.reasonCodes());
        assertTrue(ac.evidenceIds().isEmpty());
    }

    @Test
    void emptyRequiredKeyListIsTreatedAsNoMapping() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(new MappingRef("AC-1", 1, List.of(), 1)),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", pass("rejectsNegative"))));

        assertEquals(List.of("NO_MAPPING"), only(result).reasonCodes());
    }

    @Test
    void zeroReportsIsNoReport() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of());

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertEquals(List.of("NO_REPORT"), ac.reasonCodes());
    }

    // ------------------------------------------------------------------ run integrity gate

    @Test
    void incompleteRunNeverYieldsFailedFromResidualFailures() {
        Result result = evaluate(run(false, 1, "FINISHED"),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", failure("rejectsNegative"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertEquals(List.of("INCOMPLETE_RUN"), ac.reasonCodes());
        assertFalse(ac.reasonCodes().contains("TEST_FAILED"));
    }

    @Test
    void runStatusReasonsAreMappedDeterministically() {
        List<ReportFile> passingReport = List.of(
                report("target/surefire-reports/TEST-demo.PriceTest.xml", pass("rejectsNegative")));
        List<CriterionRef> criterion = List.of(new CriterionRef("AC-1", 1));
        List<MappingRef> mapped = List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative"));

        assertEquals(List.of("COMPILE_FAILED"),
                evaluate(run(true, 1, "COMPILE_FAILED"), criterion, mapped, passingReport)
                        .criteria().get(0).reasonCodes());

        assertEquals(List.of("RUN_TIMEOUT"),
                evaluate(run(false, 1, "TIMEOUT"), criterion, mapped, passingReport)
                        .criteria().get(0).reasonCodes());

        assertEquals(List.of("INCOMPLETE_RUN"),
                evaluate(run(false, 1, "CANCELLED"), criterion, mapped, passingReport)
                        .criteria().get(0).reasonCodes());
    }

    @Test
    void changedHashesDuringRunAreSnapshotChanged() {
        RunInfo changed = new RunInfo("run-1", "snapshot-1", HASH, HASH, "b".repeat(64), HASH, HASH,
                true, 0, "FINISHED", START, END);
        Result result = evaluate(changed,
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", pass("rejectsNegative"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertTrue(ac.reasonCodes().contains("SNAPSHOT_CHANGED"));
    }

    // ------------------------------------------------------------------ report freshness

    @Test
    void leftoverReportFromAnEarlierRunIsStaleNotEvidence() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(reportWithTimestamp("2020-01-01T10:00:00", pass("rejectsNegative"))));

        EvaluatedCriterion ac = only(result);
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, ac.status());
        assertEquals(List.of("STALE"), ac.reasonCodes());
        assertEquals(1, ac.evidenceIds().size());
        String staleId = ac.evidenceIds().get(0);
        EvidenceItem fileRow = result.evidence().stream()
                .filter(e -> e.evidenceId().equals(staleId)).findFirst().orElseThrow();
        assertEquals("STALE", fileRow.parseStatus());
        assertEquals(1, result.evidence().size(), "stale reports must not create testcase evidence rows");
    }

    @Test
    void reportTimestampInsideTheRunWindowIsFresh() {
        String localTimestamp = START.atZone(ZoneId.systemDefault()).toLocalDateTime().toString();
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(reportWithTimestamp(localTimestamp, pass("rejectsNegative"))));

        assertEquals(AcceptanceStatus.VERIFIED, only(result).status());
    }

    @Test
    void tamperedReportContentIsRejectedBeforeAnyVerdict() {
        assertThrows(ReportRejectedException.class, () -> evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(new ReportFile("target/surefire-reports/TEST-demo.PriceTest.xml",
                        "c".repeat(64), reportXml(null, pass("rejectsNegative"))))));
    }

    // ------------------------------------------------------------------ evidence traceability

    @Test
    void evidenceRowsCarryExactKeysAndRawXml() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-1", 1)),
                List.of(mapping("AC-1", 1, "demo.PriceTest#rejectsNegative")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml", pass("rejectsNegative"))));

        assertEquals(2, result.evidence().size());
        EvidenceItem fileRow = result.evidence().get(0);
        assertEquals(null, fileRow.testcaseKey());
        assertEquals("PARSED", fileRow.parseStatus());
        assertTrue(fileRow.rawXml().contains("<testsuite"));
        EvidenceItem testcaseRow = result.evidence().get(1);
        assertEquals("demo.PriceTest#rejectsNegative", testcaseRow.testcaseKey());
        assertTrue(testcaseRow.rawXml().contains("rejectsNegative"));
        assertEquals(List.of(testcaseRow.evidenceId()), only(result).evidenceIds());
    }

    @Test
    void oneRunProducesAllThreeVerdictsIndependently() {
        Result result = evaluate(run(),
                List.of(new CriterionRef("AC-PASS", 3), new CriterionRef("AC-FAIL", 2), new CriterionRef("AC-NONE", 1)),
                List.of(mapping("AC-PASS", 3, "demo.PriceTest#rejectsNegative"),
                        mapping("AC-FAIL", 2, "demo.PriceTest#acceptsZero")),
                List.of(report("target/surefire-reports/TEST-demo.PriceTest.xml",
                        pass("rejectsNegative"), failure("acceptsZero"))));

        assertEquals(3, result.criteria().size());
        assertEquals(AcceptanceStatus.VERIFIED, result.criteria().get(0).status());
        assertEquals(AcceptanceStatus.FAILED, result.criteria().get(1).status());
        assertEquals(AcceptanceStatus.NEEDS_EVIDENCE, result.criteria().get(2).status());
        assertEquals(List.of("NO_MAPPING"), result.criteria().get(2).reasonCodes());
    }
}
