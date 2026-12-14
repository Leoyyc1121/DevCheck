package edu.devcheck.it.env;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DevCheckLauncherTest {
    @TempDir Path home;

    @Test void oneClickKeepsBackendCredentialsOutOfTheBuild() throws Exception {
        // Exercise the actual host script with a marker-only wrapper and an isolated runtime probe.
        boolean win = DevCheckLauncher.WINDOWS;
        String entry = win ? "Start-DevCheck.cmd" : "Start-DevCheck.command";
        Path root = Path.of("").toAbsolutePath();
        if (!Files.exists(root.resolve(entry))) root = root.getParent();
        Files.copy(root.resolve(entry),home.resolve(entry));
        String wrapper = win
                ? "@echo off\r\nif defined DEV_CHECK_MODEL_KEY exit /b 41\r\n"
                  + "if defined DEV_CHECK_MODEL_PROFILE exit /b 42\r\nif defined DEV_CHECK_SESSION_SECRET exit /b 43\r\n"
                  + "echo ok>build.ok\r\nexit /b 0\r\n"
                : "#!/bin/sh\n[ -z \"$DEV_CHECK_MODEL_KEY$DEV_CHECK_MODEL_PROFILE$DEV_CHECK_SESSION_SECRET\" ] || exit 41\ntouch build.ok\n";
        Files.writeString(home.resolve(win ? "mvnw.cmd" : "mvnw"),wrapper);
        var source = Files.writeString(home.resolve("DevCheckRuntimeHarness.java"),"""
                package edu.devcheck.it.env;
                public class DevCheckRuntimeHarness {
                    public static void main(String[] args) {
                        if (!"launch".equals(args[0]) || !"synthetic".equals(System.getenv("DEV_CHECK_MODEL_KEY"))
                                || !"profile".equals(System.getenv("DEV_CHECK_MODEL_PROFILE"))
                                || !"http://127.0.0.1:18081".equals(System.getenv("DEV_CHECK_BACKEND_URL"))
                                || System.getenv("DEV_CHECK_SESSION_SECRET")!=null) System.exit(44);
                    }
                }
                """);
        Path classes = Files.createDirectories(home.resolve("devcheck-it/target/classes"));
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,
                "-proc:none","-d",classes.toString(),source.toString()));
        var cmd = win ? new ProcessBuilder("cmd.exe","/d","/c",entry) : new ProcessBuilder("sh",entry);
        cmd.environment().putAll(Map.of("JAVA_HOME",System.getProperty("java.home"),
                "DEV_CHECK_MODEL_KEY","synthetic","DEV_CHECK_MODEL_PROFILE","profile",
                "DEV_CHECK_SESSION_SECRET","expired","DEV_CHECK_NONINTERACTIVE","1"));
        cmd.environment().put("DEV_CHECK_BACKEND_URL","http://127.0.0.1:18081");
        var process = cmd.directory(home.toFile()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(30,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0,process.exitValue());
            assertTrue(Files.isRegularFile(home.resolve("build.ok")));
        } finally { process.destroyForcibly(); }
    }

    @Test void modelVariablesAreRemovedFromNonServerChildren() {
        var env = new java.util.HashMap<>(Map.of("DEV_CHECK_MODEL_KEY", "synthetic",
                "DEV_CHECK_MODEL_PROFILE", "deepseek-flash", "Dev_Check_Model_Key", "mixedCase",
                "DEV_CHECK_SESSION_SECRET","expired", "PATH", "tools"));
        DevCheckLauncher.clearModelEnvironment(env);
        assertEquals(Map.of("PATH","tools"),env);
    }

    @Test void protectedKeySurvivesRelaunchAndNeverResetsExistingData() throws Exception {
        assertThrows(IOException.class, () -> LocalDatabase.localPassword(home,true));
        String first = LocalDatabase.localPassword(home,false);
        assertTrue(first.matches("[0-9a-f]{64}"));
        assertEquals(first, LocalDatabase.localPassword(home,true));
        Path key = home.resolve("desktop-db.key");
        if (Files.getFileStore(key).supportsFileAttributeView("posix")) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(key));
        }
        Files.writeString(key,"corrupt");
        assertThrows(IOException.class, () -> LocalDatabase.localPassword(home,true));
        assertEquals("corrupt",Files.readString(key));
    }

    @Test void existingDatabaseDoesNotNeedDockerOrGenerateCredentials() throws Exception {
        String url = "jdbc:postgresql://127.0.0.1:55440/devcheck";
        assertThrows(IOException.class, () -> LocalDatabase.open(home,Map.of("DEV_CHECK_DB_URL",url)));
        try (var db = LocalDatabase.open(home,Map.of("DEV_CHECK_DB_URL",url,
                "DEV_CHECK_DB_USER","demo","DEV_CHECK_DB_PASSWORD","example-only"))) {
            assertEquals(url,db.url);
            assertEquals("demo",db.user);
        }
        assertFalse(Files.exists(home.resolve("desktop-db.key")));
    }

    @Test void portReuseRequiresHealthyRealBackendAndRejectsMockOrUnrelatedServices() throws Exception {
        var payload = new AtomicReference<>("unrelated");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/health/ready", exchange -> {
            try (exchange) {
                byte[] bytes = payload.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            URI base = URI.create("http://127.0.0.1:" + port);
            assertTrue(DevCheckLauncher.listening(port));
            for (String bad : new String[]{"unrelated", "{\"status\":\"UP\",\"mode\":\"FIXTURE\"}",
                    "{\"status\":\"DOWN\",\"mode\":\"REAL\"}", "{\"status\":\"UP\",\"mode\":\"FAKE\"}"}) {
                payload.set(bad);
                assertThrows(IOException.class, () -> DevCheckLauncher.requireReal(base));
            }
            payload.set("{\"status\":\"UP\",\"mode\":\"REAL\"}");
            DevCheckLauncher.requireReal(base);
        } finally {
            server.stop(0);
        }
    }

    @Test void explicitBackendSkipsBootstrapAndSendsNoSecretsToDesktop() throws Exception {
        // Run the same Java entry as the EXE and scripts, substituting a probe only for JavaFX.
        Path output=Files.createDirectories(home.resolve("devcheck-desktop/target"));
        Path source=home.resolve("Launcher.java");
        Files.writeString(source,"""
                package edu.devcheck.desktop;
                public final class Launcher {
                    public static void main(String[] args) throws Exception {
                        if (!"true".equals(System.getenv("DEV_CHECK_AUTO_CONNECT"))
                                || !"http://127.0.0.1:18081".equals(System.getenv("DEV_CHECK_BACKEND_URL"))
                                || System.getenv("DEV_CHECK_SESSION_SECRET")!=null
                                || System.getenv("DEV_CHECK_MODEL_KEY")!=null
                                || System.getenv("DEV_CHECK_DB_PASSWORD")!=null) System.exit(46);
                        java.nio.file.Files.writeString(java.nio.file.Path.of("desktop-opened"),"ok");
                    }
                }
                """);
        assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler()
                .run(null,null,null,"-d",home.toString(),source.toString()));
        Files.writeString(output.resolve("desktop-launch.txt"),"maven\n"+home+"\n");
        String classpath=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        Path javaBin=Path.of(System.getProperty("java.home"),"bin",DevCheckLauncher.WINDOWS?"java.exe":"java");
        var command=new ProcessBuilder(javaBin.toString(),"-Duser.home="+home,"-Ddevcheck.it.repo.root="+home,
                "-cp",classpath,DevCheckRuntimeHarness.class.getName(),"launch").directory(home.toFile())
                .redirectErrorStream(true).redirectOutput(home.resolve("probe.log").toFile());
        command.environment().put("DEV_CHECK_BACKEND_URL","http://127.0.0.1:18081");
        for (String key:new String[]{"DEV_CHECK_SESSION_SECRET","DEV_CHECK_MODEL_KEY","DEV_CHECK_DB_PASSWORD"})
            command.environment().put(key,"synthetic");
        Process process=command.start();
        try {
            assertTrue(process.waitFor(25,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0,process.exitValue(),()->"See isolated probe output");
            assertEquals("ok",Files.readString(home.resolve("desktop-opened")));
            assertTrue(Files.readString(home.resolve("probe.log")).contains("No local services"));
        } finally { process.destroyForcibly(); }
    }
}
