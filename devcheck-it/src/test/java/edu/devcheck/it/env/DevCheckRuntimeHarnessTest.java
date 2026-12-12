package edu.devcheck.it.env;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DevCheckRuntimeHarnessTest {
    @TempDir
    Path runtimeDir;

    @Test
    void stopDiscardsLegacyAndReusedPidRecordsWithoutStoppingTheProcess() throws Exception {
        Path source = Files.writeString(runtimeDir.resolve("WaitingProcess.java"),
                "class WaitingProcess { public static void main(String[] args) throws Exception {"
                        + " Thread.sleep(30_000); } }");
        Path java = ProcessHandle.current().info().command().map(Path::of).orElseThrow();
        Process unrelated = new ProcessBuilder(java.toString(), source.toString()).start();
        try (DevCheckRuntimeHarness harness = new DevCheckRuntimeHarness(
                Path.of("."), 8080, 19990, runtimeDir)) {
            for (String record : new String[]{
                    Long.toString(unrelated.pid()),
                    unrelated.pid() + "\n" + Instant.EPOCH + "\n" + java
            }) {
                Files.writeString(harness.pidFilePath(), record);
                assertFalse(harness.isWildFlyRunning());
                harness.stopWildFly();
                assertTrue(unrelated.isAlive());
                assertFalse(Files.exists(harness.pidFilePath()));
            }
        } finally {
            unrelated.destroyForcibly();
            assertTrue(unrelated.waitFor(5, TimeUnit.SECONDS));
        }
    }
}
