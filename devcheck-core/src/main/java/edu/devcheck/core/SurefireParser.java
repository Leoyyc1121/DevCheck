package edu.devcheck.core;

import edu.devcheck.contracts.ContentHashes;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Secure, deterministic parser for one Surefire XML report uploaded with a TestRun (DEV-005).
 *
 * <p>Rejects (with {@link ReportRejectedException}) anything the upload contract cannot vouch for:
 * a SHA-256 that does not match the uploaded bytes, non-relative paths, oversized payloads,
 * DOCTYPE declarations or external entities, and documents that are not Surefire test suites.
 * Malformed or empty uploads never become acceptance evidence; they are rejected before any
 * persistence (see design.md "验收判定顺序" step 2).
 */
public final class SurefireParser {
    /** Matches the server-side limit for the total uploaded report payload. */
    public static final int MAX_REPORT_BYTES = 10 * 1024 * 1024;
    public static final int MAX_TESTCASES_PER_REPORT = 100_000;

    public enum Outcome {
        PASS, FAILURE, ERROR, SKIPPED
    }

    /** One parsed testcase; {@code rawElement} is a serialized fragment; the original document is retained on its file row. */
    public record TestCase(String key, Outcome outcome, String rawElement, String diagnostic) {
        public TestCase(String key, Outcome outcome, String rawElement) {
            this(key, outcome, rawElement, "");
        }
    }

    /** One parsed report; {@code suiteTimestamp} is the earliest parseable suite timestamp, or null. */
    public record ParsedReport(String path, String reportHash, Instant suiteTimestamp, Instant latestSuiteTimestamp,
                               List<TestCase> testCases) {
        public ParsedReport(String path, String hash, Instant timestamp, List<TestCase> cases) {
            this(path, hash, timestamp, timestamp, cases);
        }

        public ParsedReport {
            testCases = List.copyOf(testCases);
        }
    }

    /** A rejected upload. The message never includes raw XML or credentials. */
    public static final class ReportRejectedException extends RuntimeException {
        private final String code;

        public ReportRejectedException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    /**
     * Validates and parses one uploaded Surefire report.
     *
     * @throws ReportRejectedException when the path/hash/size/document are not acceptable
     */
    public ParsedReport parse(String path, String expectedSha256, String xml) {
        if (path == null || xml == null || xml.isBlank()) {
            throw new ReportRejectedException("REPORT_INVALID", "Report path and XML content are required");
        }
        String normalizedPath;
        try {
            normalizedPath = ContentHashes.relativePath(path);
        } catch (IllegalArgumentException invalidPath) {
            throw new ReportRejectedException("REPORT_PATH_INVALID",
                    "Report path must be project-relative");
        }
        if (normalizedPath.length() > 1024 || !normalizedPath.matches("target/surefire-reports/TEST-[^/]+\\.xml")) {
            throw new ReportRejectedException("REPORT_PATH_INVALID", "Expected a current Surefire TEST-*.xml report");
        }
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_REPORT_BYTES) {
            throw new ReportRejectedException("REPORT_TOO_LARGE",
                    "Report " + normalizedPath + " exceeds the per-report size limit");
        }
        String actualHash = ContentHashes.sha256(bytes);
        if (expectedSha256 == null || !actualHash.equals(expectedSha256)) {
            throw new ReportRejectedException("REPORT_HASH_MISMATCH",
                    "Report " + normalizedPath + " SHA-256 does not match the uploaded content");
        }

        Document document;
        try {
            document = newDocumentBuilder().parse(new InputSource(new StringReader(xml.startsWith("\uFEFF") ? xml.substring(1) : xml)));
        } catch (SAXParseException malformed) {
            throw new ReportRejectedException("REPORT_INVALID",
                    "Report " + normalizedPath + " is not well-formed XML:" + lineColumn(malformed));
        } catch (SAXException | IOException | ParserConfigurationException invalid) {
            throw new ReportRejectedException("REPORT_INVALID",
                    "Report " + normalizedPath + " could not be parsed");
        }

        Element root = document.getDocumentElement();
        if (root == null) {
            throw new ReportRejectedException("REPORT_INVALID",
                    "Report " + normalizedPath + " has no document element");
        }
        List<Element> suites;
        switch (root.getTagName()) {
            case "testsuite" -> suites = List.of(root);
            case "testsuites" -> suites = childElements(root, "testsuite");
            default -> throw new ReportRejectedException("REPORT_INVALID",
                    "Report " + normalizedPath + " is not a Surefire testsuite document");
        }

        List<TestCase> testCases = new ArrayList<>();
        Instant earliestTimestamp = null;
        Instant latestTimestamp = null;
        for (Element suite : suites) {
            Instant timestamp = parseTimestamp(suite.getAttribute("timestamp"));
            if (timestamp != null && (earliestTimestamp == null || timestamp.isBefore(earliestTimestamp))) {
                earliestTimestamp = timestamp;
            }
            if (timestamp != null && (latestTimestamp == null || timestamp.isAfter(latestTimestamp))) {
                latestTimestamp = timestamp;
            }
            int start = testCases.size();
            for (Element testCase : childElements(suite, "testcase")) {
                String name = testCase.getAttribute("name");
                String classname = testCase.getAttribute("classname");
                if (name.isBlank() || classname.isBlank()) {
                    throw new ReportRejectedException("REPORT_INVALID",
                            "Report " + normalizedPath + " contains a testcase without name/classname");
                }
                String key = classname + "#" + name;
                if (key.length() > 512) {
                    throw new ReportRejectedException("REPORT_INVALID", "Testcase key exceeds the storage limit");
                }
                Outcome outcome = outcomeOf(testCase);
                testCases.add(new TestCase(key, outcome, serialize(testCase), diagnostic(testCase, outcome)));
                if (testCases.size() > MAX_TESTCASES_PER_REPORT) {
                    throw new ReportRejectedException("REPORT_INVALID",
                            "Report " + normalizedPath + " contains too many testcases");
                }
            }
            validateCounts(suite, testCases.subList(start, testCases.size()));
        }
        if ("testsuites".equals(root.getTagName())) {
            validateCounts(root, testCases);
        }
        return new ParsedReport(normalizedPath, actualHash, earliestTimestamp, latestTimestamp, testCases);
    }

    private static DocumentBuilder newDocumentBuilder() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setAttribute("jdk.xml.maxElementDepth", "64");
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setNamespaceAware(false);
        factory.setValidating(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
        builder.setErrorHandler(new ErrorHandler() {
            @Override
            public void warning(SAXParseException exception) {
                // ignore: warnings never change the deterministic result
            }

            @Override
            public void error(SAXParseException exception) throws SAXException {
                throw exception;
            }

            @Override
            public void fatalError(SAXParseException exception) throws SAXException {
                throw exception;
            }
        });
        return builder;
    }

    private static List<Element> childElements(Element parent, String tagName) {
        List<Element> matches = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element element && tagName.equals(element.getTagName())) {
                matches.add(element);
            }
        }
        return matches;
    }

    private static void validateCounts(Element suite, List<TestCase> cases) {
        int failures = 0, errors = 0, skipped = 0;
        for (var item : cases) {
            switch (item.outcome()) {
                case FAILURE -> failures++;
                case ERROR -> errors++;
                case SKIPPED -> skipped++;
                case PASS -> { }
            }
        }
        count(suite, "tests", cases.size());
        count(suite, "failures", failures);
        count(suite, "errors", errors);
        count(suite, "skipped", skipped);
    }

    private static void count(Element suite, String name, int actual) {
        if (!suite.hasAttribute(name)) return;
        try {
            if (Integer.parseInt(suite.getAttribute(name)) == actual) return;
        } catch (NumberFormatException invalid) {
            // Return only a fixed diagnostic, never XML input.
        }
        throw new ReportRejectedException("REPORT_INVALID", "Inconsistent Surefire " + name + " count");
    }

    // Never promote an arbitrary assertion message, path, stdout or stack trace into a verdict.
    private static final String SCALAR = "(true|false|null|-?\\d{1,16}(?:\\.\\d{1,12})?)";
    private static final java.util.regex.Pattern ASSERTION = java.util.regex.Pattern.compile(
            "expected:\\s*<" + SCALAR + ">\\s*but was:\\s*<" + SCALAR + ">");
    private static final java.util.regex.Pattern LOCATION = java.util.regex.Pattern.compile(
            "\\(([\\p{javaJavaIdentifierPart}]{1,160}\\.java:\\d{1,7})\\)");

    private static String diagnostic(Element test, Outcome outcome) {
        if (outcome != Outcome.FAILURE && outcome != Outcome.ERROR) return "";
        String tag = outcome == Outcome.ERROR ? "error" : "failure";
        Node node = test.getFirstChild();
        while (!(node instanceof Element e && tag.equals(e.getTagName()))) node = node.getNextSibling();
        Element marker = (Element) node;
        String body = marker.getTextContent();
        String message = marker.getAttribute("message");
        var values = ASSERTION.matcher(message.isBlank() ? body : message);
        String type = marker.getAttribute("type");
        String reason = outcome == Outcome.ERROR ? "执行时抛出异常" : "断言未满足";
        if (values.find()) reason = "预期为 " + values.group(1) + "，实际为 " + values.group(2);
        else if (type.matches("[\\w.$]{1,160}(Exception|Error)")) reason += "（" + type + "）";
        String qualified = test.getAttribute("classname");
        String file = qualified.substring(qualified.lastIndexOf('.') + 1).split("\\$", 2)[0] + ".java:";
        var location = LOCATION.matcher(body);
        while (location.find()) {
            if (location.group(1).startsWith(file)) {
                reason += "，测试位置 " + location.group(1);
                break;
            }
        }
        return reason;
    }

    private static Outcome outcomeOf(Element testCase) {
        Outcome outcome = Outcome.PASS;
        for (Node node = testCase.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element element)) continue;
            Outcome marker = switch (element.getTagName()) {
                case "failure" -> Outcome.FAILURE;
                case "error" -> Outcome.ERROR;
                case "skipped" -> Outcome.SKIPPED;
                case "system-out", "system-err", "properties" -> null;
                default -> throw new ReportRejectedException("REPORT_INVALID", "Unsupported testcase result");
            };
            if (marker == null) continue;
            if (outcome != Outcome.PASS) {
                throw new ReportRejectedException("REPORT_INVALID", "Conflicting testcase results");
            }
            outcome = marker;
        }
        return outcome;
    }

    private static String serialize(Element element) {
        try {
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            transformer.setOutputProperty(OutputKeys.INDENT, "no");
            StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(element), new StreamResult(writer));
            return writer.toString();
        } catch (TransformerException unavailable) {
            // Serialization is for display/traceability only; never fail the deterministic run for it.
            return "<testcase name=\"" + element.getAttribute("name") + "\" classname=\""
                    + element.getAttribute("classname") + "\"/>";
        }
    }

    private static Instant parseTimestamp(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value).atZone(ZoneId.systemDefault()).toInstant();
        } catch (DateTimeParseException ignored) {
            // try other ISO shapes below
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            // try offset form below
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            throw new ReportRejectedException("REPORT_INVALID", "Invalid suite timestamp");
        }
    }

    private static String lineColumn(SAXParseException exception) {
        if (exception.getLineNumber() <= 0) {
            return "";
        }
        return " (line " + exception.getLineNumber() + ", column " + exception.getColumnNumber() + ")";
    }
}
