package edu.devcheck.it.env;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.devcheck.contracts.BackendTarget;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

/** Desktop session owner. Runs in a standalone JVM after the credential-free build. */
public final class DevCheckLauncher {
    static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static final String BASE = BackendTarget.DEFAULT;
    private static final ObjectMapper JSON = new ObjectMapper();
    private DevCheckLauncher() {}

    static void launch(Path root) throws Exception {
        Path home = Files.createDirectories(Path.of(System.getProperty("user.home"), ".devcheck"));
        try (var file = FileChannel.open(home.resolve("desktop.lock"), StandardOpenOption.CREATE,
                     StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
             var lock = file.tryLock()) {
            if (lock == null) {
                System.out.println("DevCheck is already running or starting. Check the existing window.");
                return;
            }
            System.out.println("[DevCheck 1/3] Checking the local backend...");
            String configured = System.getenv(BackendTarget.ENV);
            if (configured != null && !configured.isBlank()) {
                // The workbench performs /health/ready and mode checks with a retry action.
                // Invalid configuration also goes to the editor, never to the bootstrap path.
                System.out.println("[DevCheck 2/3] External target selected. No local services will be started.");
                desktop(root, null);
                return;
            }
            if (listening(8080)) {
                requireReal(URI.create(BASE));
                System.out.println("[DevCheck 2/3] Reusing existing REAL server. It will stay running.");
                desktop(root,null);
                return;
            }
            if (listening(19990)) {
                throw new IOException("Management port 19990 is busy. Stop the conflicting service first.");
            }
            try (var db = LocalDatabase.open(home, System.getenv())) {
                var harness = new DevCheckRuntimeHarness(root, 8080, 19990,
                        root.resolve("devcheck-it/target/wildfly-runtime"), db.url, db.user, db.password);
                if (harness.isWildFlyRunning() || listening(8080)) {
                    throw new IOException("Another server is starting. Wait for its health check and retry.");
                }
                try (harness) {
                    harness.verifyPostgresOrThrow();
                    System.out.println("[DevCheck 2/3] PostgreSQL ready. Starting WildFly...");
                    byte[] random = new byte[32];
                    new java.security.SecureRandom().nextBytes(random);
                    String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
                    harness.startWildFly(Map.of(), Map.of("DEV_CHECK_MODE","REAL",
                            "DEV_CHECK_SESSION_SECRET",secret,
                            "DEV_CHECK_TEST_HANDLERS","disabled"), true, false);
                    requireReal(URI.create(BASE));
                    desktop(root,secret);
                }
            }
            System.out.println("DevCheck session closed. Database data retained.");
        }
    }

    static boolean listening(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 500);
            return true;
        } catch (IOException unavailable) {
            return false;
        }
    }

    static void requireReal(URI backend) throws IOException, InterruptedException {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()) {
            var req = HttpRequest.newBuilder(backend.resolve("/api/health/ready"))
                    .timeout(Duration.ofSeconds(8)).build();
            var response = client.send(req, HttpResponse.BodyHandlers.ofString());
            var data = JSON.readTree(response.body());
            if (response.statusCode() == 200 && data != null && data.path("status").asText().equals("UP")
                    && data.path("mode").asText().equals("REAL")) return;
        } catch (IOException invalidResponse) {
            // Avoid echoing arbitrary response bodies in diagnostics.
        }
        throw new IOException("Port " + backend.getPort() + " is occupied but DevCheck is not ready in REAL mode. "
                + "Check the existing service and its database. No process was stopped.");
    }

    static void clearModelEnvironment(Map<String,String> env) {
        env.keySet().removeIf(k -> k.toUpperCase(Locale.ROOT).startsWith("DEV_CHECK_MODEL_")
                || k.equalsIgnoreCase("DEV_CHECK_SESSION_SECRET"));
    }

    private static void desktop(Path root,String secret) throws IOException, InterruptedException {
        System.out.println("[DevCheck 3/3] Opening JavaFX. Close the desktop to end this session.");
        var paths = Files.readAllLines(root.resolve("devcheck-desktop/target/desktop-launch.txt"));
        if (paths.size()!=2 || paths.stream().anyMatch(String::isBlank))
            throw new IOException("Desktop runtime paths unavailable. Restart via the DevCheck launcher.");
        var java = Path.of(System.getProperty("java.home"), "bin", WINDOWS ? "java.exe" : "java");
        var command = new ProcessBuilder(java.toString(), "-Ddc.maven.home=" + paths.get(0),
                "-cp", paths.get(1), "edu.devcheck.desktop.Launcher").directory(root.toFile()).inheritIO();
        var env = command.environment();
        env.keySet().removeIf(k -> k.toUpperCase(Locale.ROOT).startsWith("DEV_CHECK_DB_") || k.equalsIgnoreCase("POSTGRES_PASSWORD"));
        clearModelEnvironment(env);
        if (secret!=null && !BackendTarget.resolve(null,env.get(BackendTarget.ENV)).external())
            env.put("DEV_CHECK_SESSION_SECRET",secret);
        env.put("DEV_CHECK_AUTO_CONNECT","true");
        env.put("JAVA_HOME",System.getProperty("java.home"));
        int rc = command.start().waitFor();
        if (rc != 0) throw new IOException("JavaFX exited with code " + rc + ". Check JDK and graphical display.");
    }
}
