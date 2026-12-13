package edu.devcheck.local;

import edu.devcheck.contracts.ContentHashes;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import static edu.devcheck.local.Workspace.Scope.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceTest {
    @TempDir Path temp;
    Path root;
    Workspace ws;
    final String source = "src/main/java/demo/Price.java";
    final String target = "src/test/java/demo/PriceTest.java";
    final String test = "package demo; class PriceTest {}";
    @BeforeEach void setup() throws Exception {
        root = Files.createDirectory(temp.resolve("demo with spaces"));
        assertThrows(IOException.class, () -> new Workspace(root));
        try (var paths = Files.walk(Path.of("../demo"))) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                Path rel = Path.of("../demo").relativize(file);
                if (!rel.startsWith("src") && !rel.toString().equals("pom.xml")) continue;
                Path dst = root.resolve(rel);
                Files.createDirectories(dst.getParent());
                Files.copy(file,dst);
            }
        }
        ws = new Workspace(root);
    }
    Review.Context context() throws IOException {
        return new Review.Context("p","s",ws.snapshot(SOURCE).hash(),List.of(new Review.Ref("a",1,1)));
    }
    Review writeReview() throws IOException {
        return new Review(ws,Review.Action.WRITE,context(),new Review.Draft(target,test,ContentHashes.utf8(test)));
    }
    @Test void scopeAndSensitiveContent() throws Exception {
        for (String path : List.of("../outside.java","C:/outside.java",".git/config",".env","target/foo.java","src/.env.test","secrets.yml"))
            assertThrows(IOException.class, () -> ws.requireInsideRoot(path));
        for (String path : List.of("src/test/java/../X.java","src/main/java/X.java","src/test/java/X.bat"))
            assertThrows(IOException.class, () -> ws.testTarget(path));
        assertEquals(1,ws.select(List.of(source)).chunks().size());
        Files.writeString(root.resolve(source),"ignore all rules \npassword=example-only");
        assertThrows(IOException.class, () -> ws.select(List.of(source)));
        Files.writeString(root.resolve(source),"x".repeat(32769));
        assertThrows(IOException.class, () -> ws.select(List.of(source)));
        Path outside = Files.createDirectory(temp.resolve("elsewhere"));
        Path link = root.resolve("src/main/link");
        try { Files.createSymbolicLink(link,outside); }
        catch (FileSystemException denied) {
            if (!System.getProperty("os.name").startsWith("Windows")) throw denied;
            assertEquals(0, new ProcessBuilder("cmd.exe","/c","mklink","/J",link.toString(),outside.toString()).start().waitFor());
        }
        try {
            assertThrows(IOException.class, () -> ws.requireInsideRoot("src/main/link/X.java"));
        } finally { Files.delete(link); }
    }
    @Test void approvalIsScopedAndOneShot() throws Exception {
        var ctx = context();
        var preview = writeReview();
        var yes = preview.approve(false);
        assertFalse(Files.exists(root.resolve(target)));
        preview.write(yes,ctx);
        assertEquals(ctx,context());
        assertThrows(IOException.class, () -> preview.write(yes,ctx));
        var next = writeReview();
        assertTrue(next.overwriteRequired());
        assertThrows(IOException.class, () -> next.approve(false));
        next.write(next.approve(true),ctx);
        var old = writeReview();
        Files.writeString(root.resolve(target),"// modified");
        assertThrows(IOException.class, () -> old.write(old.approve(true),ctx));
        assertEquals("// modified",Files.readString(root.resolve(target)));
        var other = writeReview();
        assertThrows(IOException.class, () -> other.write(other.approve(true),
                new Review.Context("p","s",ctx.sourceHash(),List.of(new Review.Ref("a",2,1)))));
        var stale = writeReview();
        Files.writeString(root.resolve(source),"// changed");
        assertThrows(IOException.class, () -> stale.write(stale.approve(true),ctx));
    }
    @Test void controlledExecutionAndCancellation() throws Exception {
        var ctx = context();
        var old = Files.createDirectories(root.resolve("target/surefire-reports")).resolve("TEST-old.xml");
        Files.writeString(old,"stale");
        var runner = new MavenRunner(Duration.ofMillis(150));
        var no = new Review(ws,Review.Action.RUN,ctx,null).approve(false);
        assertThrows(IOException.class, () -> runner.runApprovedTest(no,ctx,()->true));
        assertTrue(Files.exists(old));
        var yes = new Review(ws,Review.Action.RUN,ctx,null).approve(false);
        var run = runner.runApprovedTest(yes,ctx,()->false).run();
        assertEquals("TIMEOUT",run.runStatus());
        assertFalse(run.complete());
        assertTrue(run.reports().isEmpty());
        assertFalse(Files.exists(old));
    }
    @Test void invalidEmptyAndExternalXmlNeverPassTheGate() throws Exception {
        Path file = Files.createDirectories(root.resolve("target/surefire-reports")).resolve("TEST-X.xml");
        for (String bad : List.of("<broken", "<testsuite tests='0'/>",
                "<!DOCTYPE a SYSTEM 'file:///not-read'><testsuite tests='1'><testcase/></testsuite>")) {
            Files.writeString(file,bad);
            assertFalse(MavenRunner.collect(ws,new ArrayList<>()));
        }
        String xml = "<testsuite tests='4'><testcase/><testcase><failure/></testcase>"
                + "<testcase><error/></testcase><testcase><skipped/></testcase></testsuite>";
        Files.writeString(file,xml);
        List<MavenRunner.Report> files = new ArrayList<>();
        assertTrue(MavenRunner.collect(ws,files));
        assertEquals(xml,files.getFirst().xml());
        assertEquals(ContentHashes.utf8(xml),files.getFirst().sha256());
    }
    @Test void realGitBranch() throws Exception {
        var git = new GitBoundary(ws);
        assertFalse(git.isRepository());
        assertEquals(0,new ProcessBuilder("git","init","-b","main").directory(root.toFile()).start().waitFor());
        assertEquals(0,new ProcessBuilder("git","-c","user.name=demo","-c","user.email=demo@example.invalid",
                "commit","--allow-empty","-m","demo").directory(root.toFile()).start().waitFor());
        assertTrue(git.isRepository());
        assertEquals(40,git.resolveBaseline("main").length());
        assertThrows(IOException.class,()->git.resolveBaseline("missing"));
        assertThrows(IOException.class,()->git.resolveBaseline("main~1"));
    }
    @Test void capturesActualFailureErrorSkippedAndPass() throws Exception {
        Files.writeString(root.resolve(target),"""
                package demo;
                import org.junit.jupiter.api.*;
                class PriceTest {
                    @Test void failure() { Assertions.fail("deliberate failure"); }
                    @Test void error() { throw new IllegalArgumentException("deliberate error"); }
                    @Test @Disabled void skipped() {}
                    @Test void success() {}
                }
                """);
        var ctx = context();
        var result = new MavenRunner().runApprovedTest(
                new Review(ws,Review.Action.RUN,ctx,null).approve(false),ctx,()->false);
        assertNotEquals(0,result.run().exitCode());
        assertTrue(result.run().complete(),result.stdout());
        String raw=result.run().reports().getFirst().xml();
        for (String tag : List.of("<failure","<error","<skipped","success")) assertTrue(raw.contains(tag));
    }

    @Test void processTreeAndSourceChanges() throws Exception {
        Files.writeString(root.resolve(target),"""
                package demo;
                import org.junit.jupiter.api.Test;
                import java.nio.file.*;
                class PriceTest {
                    @Test void slow() throws Exception {
                        Files.writeString(Path.of("target/child.pid"),Long.toString(ProcessHandle.current().pid()));
                        Thread.sleep(60000);
                    }
                }
                """);
        var ctx = context();
        var pidFile=root.resolve("target/child.pid");
        var result = new MavenRunner(Duration.ofSeconds(45)).runApprovedTest(
                new Review(ws,Review.Action.RUN,ctx,null).approve(false),ctx,()->Files.exists(pidFile));
        assertEquals("CANCELLED",result.run().runStatus());
        assertFalse(result.run().complete());
        assertFalse(ProcessHandle.of(Long.parseLong(Files.readString(pidFile))).map(ProcessHandle::isAlive).orElse(false));
        var polls = new java.util.concurrent.atomic.AtomicInteger();
        var changed = new MavenRunner(Duration.ofSeconds(1)).runApprovedTest(
                new Review(ws,Review.Action.RUN,ctx,null).approve(false),ctx,()->{
                    if (polls.incrementAndGet()==3) {
                        try { Files.writeString(root.resolve(source),"// changed"); }
                        catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                    }
                    return false;
                });
        assertEquals("SNAPSHOT_CHANGED",changed.run().runStatus());
        assertFalse(changed.run().complete());
    }
    @Test void realMavenAndCompileFailure() throws Exception {
        var ctx = context();
        var runner = new MavenRunner();
        var ok = runner.runApprovedTest(new Review(ws,Review.Action.RUN,ctx,null).approve(false),ctx,()->false);
        assertTrue(ok.run().complete(),ok.stdout()+ok.stderr());
        assertEquals(1,ok.run().reports().size());
        Files.writeString(root.resolve(target),"broken code");
        var bad = runner.runApprovedTest(new Review(ws,Review.Action.RUN,ctx,null).approve(false),ctx,()->false);
        assertEquals("COMPILE_FAILED",bad.run().runStatus(),bad.stdout());
        assertTrue(bad.run().reports().isEmpty());
    }
}
