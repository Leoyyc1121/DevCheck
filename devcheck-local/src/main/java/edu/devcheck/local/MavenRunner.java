package edu.devcheck.local;

import edu.devcheck.contracts.ContentHashes;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static edu.devcheck.local.Workspace.Scope.*;

/** Launch the Maven distribution that started DevCheck. Never invoke a script from the opened project. */
public final class MavenRunner {
    public static final Duration TIMEOUT = Duration.ofSeconds(120);
    static final int MAX_XML = 10 * 1024 * 1024;
    public record Report(String path, String sha256, String xml) {}
    public record Run(String runId, String snapshotId, String testSuiteHash,
                      String sourceHashBefore, String sourceHashAfter, String testHashBefore, String testHashAfter,
                      boolean complete, int exitCode, String runStatus, List<Review.Ref> criteria,
                      List<Report> reports, String startedAt, String endedAt) {}
    public record Result(Run run, String stdout, String stderr, String reason) {}
    private final Duration timeout;
    public MavenRunner() { this(TIMEOUT); }
    public MavenRunner(Duration timeout) {
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(TIMEOUT) > 0)
            throw new IllegalArgumentException("Maven 期限为 1–120 秒");
        this.timeout = timeout;
    }

    public Result runApprovedTest(Review.Approval decision, Review.Context current, BooleanSupplier cancelled)
            throws IOException, InterruptedException {
        var preview = decision.preview();
        Workspace ws = preview.consume(decision, Review.Action.RUN, current);
        if (cancelled.getAsBoolean()) throw new IOException("CANCELLED");
        String runId = UUID.randomUUID().toString();
        Path reports = ws.inside("target/surefire-reports");
        if (Files.exists(reports)) {
            // Keep the user's previous reports out of this run without deleting them.
            Files.move(reports, reports.resolveSibling("devcheck-previous-" + runId));
        }
        String maven = System.getProperty("dc.maven.home", System.getenv("MAVEN_HOME"));
        if (maven == null) throw new IOException("请使用项目 Maven Wrapper 启动 DevCheck");
        Path home = Path.of(maven).toRealPath();
        var pb = new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-Dmaven.home=" + home, "-Dclassworlds.conf=" + home.resolve("bin/m2.conf"),
                "-Dmaven.multiModuleProjectDirectory=" + ws.root(), "-Dfile.encoding=UTF-8",
                "-classpath", home.resolve("boot") + File.separator + "*", "org.codehaus.plexus.classworlds.launcher.Launcher",
                "-B", "-ntp", "-Dstyle.color=never", "test").directory(ws.root().toFile());
        pb.environment().keySet().removeIf(k -> k.toUpperCase(Locale.ROOT)
                .matches(".*(TOKEN|SECRET|PASSWORD|_KEY|CREDENTIAL).*|JAVA_TOOL_OPTIONS|_JAVA_OPTIONS|JDK_JAVA_OPTIONS"));
        pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
        var stdout = new ByteArrayOutputStream();
        var stderr = new ByteArrayOutputStream();
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new IOException("CANCELLED");
        Instant start = Instant.now();
        Process proc = pb.start();
        String status = "FINISHED";
        Thread out = drain(proc.getInputStream(), stdout);
        Thread err = drain(proc.getErrorStream(), stderr);
        try {
            proc.getOutputStream().close();
            long end = System.nanoTime() + timeout.toNanos();
            while (!proc.waitFor(50, TimeUnit.MILLISECONDS)) {
                if (cancelled.getAsBoolean()) { status = "CANCELLED"; break; }
                if (System.nanoTime() >= end) { status = "TIMEOUT"; break; }
            }
        } finally {
            if (proc.isAlive()) terminate(proc);
        }
        Instant ended = Instant.now();
        out.join(3000);
        err.join(3000);
        String output = redact(stdout.toString(StandardCharsets.UTF_8));
        String errors = redact(stderr.toString(StandardCharsets.UTF_8));
        int exit = proc.exitValue();
        List<Report> collected = new ArrayList<>();
        boolean valid;
        try { valid = collect(ws, collected); }
        catch (IOException e) { valid = false; }
        String sourceAfter = ws.snapshot(SOURCE).hash();
        String testAfter = ws.snapshot(TEST).hash();
        if (!sourceAfter.equals(current.sourceHash()) || !testAfter.equals(preview.suite())) status = "SNAPSHOT_CHANGED";
        if ("FINISHED".equals(status)) {
            if (exit != 0 && output.contains("COMPILATION ERROR")) status = "COMPILE_FAILED";
            else if (!valid || (exit != 0 && !output.contains("There are test failures")))
                status = "INCOMPLETE";
        }
        String reason = "INCOMPLETE".equals(status) ? (collected.isEmpty() ? "NO_REPORT" : "REPORT_INVALID") : status;
        return new Result(new Run(runId, current.snapshotId(), preview.suite(), current.sourceHash(),
                sourceAfter, preview.suite(), testAfter, status.equals("FINISHED"), exit, status,
                current.criteria(), List.copyOf(collected), start.toString(), ended.toString()), output, errors, reason);
    }

    private static Thread drain(InputStream input, ByteArrayOutputStream result) {
        return Thread.startVirtualThread(() -> {
            try (input) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = input.read(buf)) >= 0)
                    result.write(buf, 0, Math.min(n, 2_000_000 - result.size()));
            } catch (IOException ignored) { /* Pipe closed when cancelled. */ }
        });
    }
    private static String redact(String log) {
        return log.replaceAll("(?im)^.*(?:authorization|password|api[_-]?key|token|secret)[ :=].*$", "[REDACTED]");
    }

    static void terminate(Process proc) throws InterruptedException, IOException {
        List<ProcessHandle> children = proc.descendants().toList().reversed();
        children.forEach(ProcessHandle::destroyForcibly);
        proc.destroyForcibly();
        if (!proc.waitFor(5, TimeUnit.SECONDS)) throw new IOException("无法停止 Maven");
        for (var child : children) {
            if (child.isAlive()) {
                child.destroyForcibly();
                try { child.onExit().get(3, TimeUnit.SECONDS); }
                catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ex) {
                    throw new IOException("无法停止 Maven 子进程");
                }
            }
        }
    }

    static boolean collect(Workspace ws, List<Report> files) throws IOException {
        Path dir = ws.inside("target/surefire-reports");
        if (!Files.isDirectory(dir)) return false;
        long total = 0;
        boolean valid = true;
        try (var entries = Files.newDirectoryStream(dir,"TEST-*.xml")) {
            for (Path name : entries) {
                String path = "target/surefire-reports/" + name.getFileName();
                Path xml = ws.inside(path);
                total += Files.size(xml);
                if (total > MAX_XML || !Files.isRegularFile(xml, LinkOption.NOFOLLOW_LINKS)) return false;
                String text = Files.readString(xml);
                files.add(new Report(path, ContentHashes.utf8(text), text));
                valid &= wellFormedSuite(text);
            }
        }
        files.sort(Comparator.comparing(Report::path));
        return valid && !files.isEmpty();
    }

    // Structural gate only. DEV-005 owns parsing outcomes, mapping and acceptance.
    private static boolean wellFormedSuite(String text) {
        return !testKeys(text).isEmpty();
    }

    /** Preserve XML names verbatim for parameterized invocations. Only the server decides outcomes. */
    public static List<String> testKeys(String text) {
        try {
            var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            var suite = builder.parse(new org.xml.sax.InputSource(new StringReader(text))).getDocumentElement();
            var cases = suite.getElementsByTagName("testcase");
            if (!"testsuite".equals(suite.getTagName())
                    || cases.getLength()!=Integer.parseInt(suite.getAttribute("tests"))) return List.of();
            var keys = new ArrayList<String>();
            for (int i=0; i<cases.getLength(); i++) {
                var test=(org.w3c.dom.Element) cases.item(i);
                keys.add(test.getAttribute("classname")+"#"+test.getAttribute("name"));
            }
            return List.copyOf(keys);
        } catch (Exception e) { return List.of(); }
    }
}
