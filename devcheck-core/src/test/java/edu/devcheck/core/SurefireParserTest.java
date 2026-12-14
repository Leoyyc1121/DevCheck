package edu.devcheck.core;

import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.core.SurefireParser.Outcome;
import edu.devcheck.core.SurefireParser.ParsedReport;
import edu.devcheck.core.SurefireParser.ReportRejectedException;
import edu.devcheck.core.SurefireParser.TestCase;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurefireParserTest {
    private final SurefireParser parser = new SurefireParser();

    static String xml(String body) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + body;
    }

    static ParsedReport parse(String path, String xml) {
        return new SurefireParser().parse(path, ContentHashes.utf8(xml), xml);
    }

    @Test
    void refusesContradictoryOrUnidentifiableCasesAndOutOfScopeReports() {
        String path = "target/surefire-reports/TEST-P.xml";
        String good = "<testsuite name='P' tests='1'><testcase classname='P' name='a'/></testsuite>";
        for (String bad : List.of(good.replace("tests='1'", "tests='2'"),
                good.replace("tests='1'", "timestamp='bad'"),good.replace("tests='1'", "failures='1'"),
                good.replace("classname='P'", ""),good.replace("/>","><failure/><skipped/></testcase>"),
                good.replace("/>","><fail/></testcase>")))
            assertThrows(SurefireParser.ReportRejectedException.class, () -> parse(path,bad),bad);
        assertThrows(SurefireParser.ReportRejectedException.class, () -> parse("target/old/TEST-P.xml",good));
    }

    @Test
    void parsesAllFourOutcomesWithExactKeys() {
        String report = xml("""
                <testsuite xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                           xsi:noNamespaceSchemaLocation="https://maven.apache.org/surefire/maven-surefire-plugin/xsd/surefire-test-report.xsd"
                           version="3.0.2" name="demo.PriceTest" time="0.162" tests="4" errors="1" skipped="1" failures="1"
                           timestamp="2026-12-13T13:49:22">
                  <properties/>
                  <testcase name="rejectsNegative" classname="demo.PriceTest" time="0.084"/>
                  <testcase name="rejectsNull" classname="demo.PriceTest" time="0.002">
                    <failure message="boom" type="java.lang.AssertionError">stack</failure>
                  </testcase>
                  <testcase name="explodes" classname="demo.PriceTest" time="0.003">
                    <error message="java.lang.IllegalStateException" type="java.lang.IllegalStateException"/>
                  </testcase>
                  <testcase name="ignored" classname="demo.PriceTest" time="0">
                    <skipped message="disabled"/>
                  </testcase>
                </testsuite>
                """);
        ParsedReport parsed = parse("target/surefire-reports/TEST-demo.PriceTest.xml", report);

        assertEquals("target/surefire-reports/TEST-demo.PriceTest.xml", parsed.path());
        assertEquals(ContentHashes.utf8(report), parsed.reportHash());
        assertNotNull(parsed.suiteTimestamp());
        List<TestCase> cases = parsed.testCases();
        assertEquals(4, cases.size());
        assertEquals("demo.PriceTest#rejectsNegative", cases.get(0).key());
        assertEquals(Outcome.PASS, cases.get(0).outcome());
        assertEquals("demo.PriceTest#rejectsNull", cases.get(1).key());
        assertEquals(Outcome.FAILURE, cases.get(1).outcome());
        assertEquals("demo.PriceTest#explodes", cases.get(2).key());
        assertEquals(Outcome.ERROR, cases.get(2).outcome());
        assertEquals("demo.PriceTest#ignored", cases.get(3).key());
        assertEquals(Outcome.SKIPPED, cases.get(3).outcome());
        assertTrue(cases.get(1).rawElement().contains("failure"));
    }

    @Test
    void keepsParametrizedNamesVerbatim() {
        String report = xml("""
                <testsuite name="demo.AddTest" tests="2">
                  <testcase name="adds(int, int)[1]" classname="demo.AddTest"/>
                  <testcase name="adds(int, int)[2]" classname="demo.AddTest"><failure/></testcase>
                </testsuite>
                """);
        ParsedReport parsed = parse("target/surefire-reports/TEST-demo.AddTest.xml", report);
        assertEquals("demo.AddTest#adds(int, int)[1]", parsed.testCases().get(0).key());
        assertEquals("demo.AddTest#adds(int, int)[2]", parsed.testCases().get(1).key());
    }

    @Test
    void supportsTestsuitesWrapper() {
        String report = xml("""
                <testsuites>
                  <testsuite name="demo.A" timestamp="2026-12-13T10:00:00">
                    <testcase name="one" classname="demo.A"/>
                  </testsuite>
                  <testsuite name="demo.B" timestamp="2026-12-13T09:00:00">
                    <testcase name="two" classname="demo.B"/>
                  </testsuite>
                </testsuites>
                """);
        ParsedReport parsed = parse("target/surefire-reports/TEST-all.xml", report);
        assertEquals(2, parsed.testCases().size());
        // earliest suite timestamp wins for staleness purposes
        assertEquals(2026, parsed.suiteTimestamp().atZone(java.time.ZoneId.systemDefault()).getYear());
        assertEquals(9, parsed.suiteTimestamp().atZone(java.time.ZoneId.systemDefault()).getHour());
    }

    @Test
    void zeroTestSuiteParsesAsEmpty() {
        String report = xml("<testsuite name=\"demo.EmptyTest\" tests=\"0\"/>");
        ParsedReport parsed = parse("target/surefire-reports/TEST-demo.EmptyTest.xml", report);
        assertTrue(parsed.testCases().isEmpty());
        assertNull(parsed.suiteTimestamp());
    }

    @Test
    void rejectsHashMismatch() {
        String report = xml("<testsuite name=\"demo.X\"/>");
        ReportRejectedException rejected = assertThrows(ReportRejectedException.class,
                () -> parser.parse("target/surefire-reports/TEST-demo.X.xml", "a".repeat(64), report));
        assertEquals("REPORT_HASH_MISMATCH", rejected.code());
    }

    @Test
    void rejectsMalformedXml() {
        String report = "<testsuite name=\"demo.X\"><testcase name=\"oops\"";
        ReportRejectedException rejected = assertThrows(ReportRejectedException.class,
                () -> parser.parse("target/surefire-reports/TEST-demo.X.xml",
                        ContentHashes.utf8(report), report));
        assertEquals("REPORT_INVALID", rejected.code());
    }

    @Test
    void rejectsDoctypeAndExternalEntities() {
        String report = "<?xml version=\"1.0\"?>\n"
                + "<!DOCTYPE testsuite [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>\n"
                + "<testsuite name=\"demo.X\"><testcase name=\"&xxe;\" classname=\"demo.X\"/></testsuite>";
        ReportRejectedException rejected = assertThrows(ReportRejectedException.class,
                () -> parser.parse("target/surefire-reports/TEST-demo.X.xml",
                        ContentHashes.utf8(report), report));
        assertEquals("REPORT_INVALID", rejected.code());
    }

    @Test
    void rejectsNonSurefireRoot() {
        String report = xml("<html><body>not a report</body></html>");
        ReportRejectedException rejected = assertThrows(ReportRejectedException.class,
                () -> parser.parse("target/surefire-reports/TEST-demo.X.xml",
                        ContentHashes.utf8(report), report));
        assertEquals("REPORT_INVALID", rejected.code());
    }

    @Test
    void rejectsTraversalAndAbsolutePaths() {
        String report = xml("<testsuite name=\"demo.X\"/>");
        for (String path : List.of("../outside.xml", "target/../../outside.xml",
                "C:\\work\\outside.xml", "/absolute/outside.xml")) {
            ReportRejectedException rejected = assertThrows(ReportRejectedException.class,
                    () -> parser.parse(path, ContentHashes.utf8(report), report), path);
            assertEquals("REPORT_PATH_INVALID", rejected.code(), path);
        }
    }

    @Test
    void rejectsTestcaseWithoutName() {
        String report = xml("<testsuite name=\"demo.X\"><testcase classname=\"demo.X\"/></testsuite>");
        ReportRejectedException rejected = assertThrows(ReportRejectedException.class,
                () -> parser.parse("target/surefire-reports/TEST-demo.X.xml",
                        ContentHashes.utf8(report), report));
        assertEquals("REPORT_INVALID", rejected.code());
    }
}
