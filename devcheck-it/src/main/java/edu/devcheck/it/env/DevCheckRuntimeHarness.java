package edu.devcheck.it.env;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Reusable standalone runtime harness for PostgreSQL 16 (deploy/compose.dev.yaml) and
 * WildFly 35 + devcheck-server (ROOT.war).
 *
 * <p>Designed for direct reuse by:
 * <ul>
 *   <li>{@code devcheck-it} Maven Failsafe integration &amp; server-restart tests</li>
 *   <li>M2 ({@code DEV-004}, {@code DEV-005}) and M3 ({@code DEV-007}) real REST/DB integration suites</li>
 *   <li>M4 ({@code DEV-009}) full regression runner and standalone developer CLI ({@code scripts/dev-env.sh})</li>
 * </ul>
 */
public final class DevCheckRuntimeHarness implements AutoCloseable {
    public static final String DEFAULT_DB_URL = "jdbc:postgresql://127.0.0.1:55432/devcheck";
    public static final String DEFAULT_DB_USER = "devcheck";
    public static final int DEFAULT_HTTP_PORT = 8080;
    public static final int DEFAULT_MGMT_PORT = 19990;
    private static final Path EPHEMERAL_ENV_FILE = Path.of("/tmp/devcheck-it-db.env");

    private final Path repoRoot;
    private final Path wildflyDistDir;
    private final Path driverJar;
    private final Path warPath;
    private final Path runtimeDir;
    private final int httpPort;
    private final int mgmtPort;
    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;

    private Process wildflyProcess;
    private final Thread shutdownHook;

    public DevCheckRuntimeHarness() {
        this(resolveDefaultRepoRoot(),
                Integer.getInteger("devcheck.it.http.port", DEFAULT_HTTP_PORT),
                Integer.getInteger("devcheck.it.mgmt.port", DEFAULT_MGMT_PORT),
                resolveDefaultRuntimeDir(resolveDefaultRepoRoot()));
    }

    public DevCheckRuntimeHarness(Path repoRoot, int httpPort, int mgmtPort, Path runtimeDir) {
        this.repoRoot = repoRoot.toAbsolutePath().normalize();
        this.httpPort = httpPort;
        this.mgmtPort = mgmtPort;
        this.runtimeDir = runtimeDir.toAbsolutePath().normalize();
        this.wildflyDistDir = resolveWildFlyDist(this.repoRoot);
        this.driverJar = resolveDriverJar(this.repoRoot);
        this.warPath = resolveWarPath(this.repoRoot);
        this.dbUrl = readSetting("devcheck.db.url", "DEV_CHECK_DB_URL", DEFAULT_DB_URL);
        this.dbUser = readSetting("devcheck.db.user", "DEV_CHECK_DB_USER", DEFAULT_DB_USER);
        this.dbPassword = resolveDbPassword();
        this.shutdownHook = new Thread(this::stopInProcessWildFlyQuietly, "devcheck-wildfly-shutdown");
        Runtime.getRuntime().addShutdownHook(this.shutdownHook);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + httpPort;
    }

    public String dbUrl() {
        return dbUrl;
    }

    public String dbUser() {
        return dbUser;
    }

    public Connection openDbConnection() throws SQLException {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    public Path runtimeDir() {
        return runtimeDir;
    }

    public Path serverLogPath() {
        return runtimeDir.resolve("standalone").resolve("log").resolve("server.log");
    }

    public Path pidFilePath() {
        return runtimeDir.resolve("wildfly.pid");
    }

    /**
     * Ensures PostgreSQL 16 is reachable and authenticates cleanly with the active ephemeral password.
     * Starts {@code deploy/compose.dev.yaml} if PostgreSQL is not yet listening, and synchronizes
     * the container's local dev role password safely via stdin if a pre-existing volume has an older secret.
     */
    public void ensurePostgresReady() {
        try {
            if (canQueryPostgres()) {
                return;
            }
        } catch (SQLException firstAttempt) {
            if ("28P01".equals(firstAttempt.getSQLState())) {
                syncContainerPasswordViaLocalSocket();
                verifyPostgresOrThrow();
                return;
            }
        }

        startPostgresCompose();
        try {
            if (canQueryPostgres()) {
                return;
            }
        } catch (SQLException afterCompose) {
            if ("28P01".equals(afterCompose.getSQLState())) {
                syncContainerPasswordViaLocalSocket();
            } else {
                throw new IllegalStateException("PostgreSQL failed readiness check: "
                        + sanitize(afterCompose.getMessage()), afterCompose);
            }
        }
        verifyPostgresOrThrow();
    }

    public void startWildFly(Map<String, String> systemProperties) {
        startWildFly(systemProperties, Map.of(), true, false);
    }

    public void startWildFly(Map<String, String> systemProperties,
                             Map<String, String> extraEnv,
                             boolean waitForReady,
                             boolean detachDaemon) {
        stopWildFly();
        waitForPortsClosed(Duration.ofSeconds(15));

        try {
            WildFlyConfigPatcher.provisionRuntimeBase(wildflyDistDir, driverJar, runtimeDir);
            deployRootWar();

            Path javaBin = resolveJavaExecutable();
            Path baseDir = runtimeDir.resolve("standalone");
            Path logDir = baseDir.resolve("log");
            Path configDir = baseDir.resolve("configuration");
            Path serverLog = logDir.resolve("server.log");
            Path consoleLog = logDir.resolve("console.log");
            Files.createDirectories(logDir);

            String modulePath = runtimeDir.resolve("modules")
                    + File.pathSeparator
                    + wildflyDistDir.resolve("modules");

            List<String> cmd = new ArrayList<>();
            cmd.add(javaBin.toString());
            cmd.add("-D[Standalone]");
            cmd.add("-Xms128m");
            cmd.add("-Xmx512m");
            cmd.add("-Djava.net.preferIPv4Stack=true");
            cmd.add("-Djava.awt.headless=true");
            cmd.add("-Djboss.modules.system.pkgs=org.jboss.byteman");
            cmd.add("-Djdk.serialFilter=maxbytes=10485760;maxdepth=128;maxarray=100000;maxrefs=300000");
            // Explicit modular JDK exports/opens for WildFly 35 on JDK 21–25 (without -Djava.security.manager=allow)
            cmd.add("--add-exports=java.desktop/sun.awt=ALL-UNNAMED");
            cmd.add("--add-exports=java.naming/com.sun.jndi.ldap=ALL-UNNAMED");
            cmd.add("--add-exports=java.naming/com.sun.jndi.url.ldap=ALL-UNNAMED");
            cmd.add("--add-exports=java.naming/com.sun.jndi.url.ldaps=ALL-UNNAMED");
            cmd.add("--add-exports=jdk.naming.dns/com.sun.jndi.dns=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.lang=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.lang.invoke=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.lang.reflect=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.io=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.net=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.security=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.util=ALL-UNNAMED");
            cmd.add("--add-opens=java.base/java.util.concurrent=ALL-UNNAMED");
            cmd.add("--add-opens=java.management/javax.management=ALL-UNNAMED");
            cmd.add("--add-opens=java.naming/javax.naming=ALL-UNNAMED");

            cmd.add("-Dorg.jboss.boot.log.file=" + serverLog);
            cmd.add("-Dlogging.configuration=file:" + configDir.resolve("logging.properties").toUri().getRawPath());

            int portOffset = Math.max(0, httpPort - DEFAULT_HTTP_PORT);
            int httpsPort = 18443 + portOffset;
            int ajpPort = 18009 + portOffset;
            int txnRecoveryPort = 14712 + portOffset;
            int txnStatusPort = 14713 + portOffset;

            for (Map.Entry<String, String> entry : systemProperties.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().startsWith("java.security.manager")) {
                    cmd.add("-D" + entry.getKey() + "=" + entry.getValue());
                }
            }

            cmd.add("-jar");
            cmd.add(wildflyDistDir.resolve("jboss-modules.jar").toString());
            cmd.add("-mp");
            cmd.add(modulePath);
            cmd.add("org.jboss.as.standalone");
            cmd.add("-Djboss.home.dir=" + wildflyDistDir);
            cmd.add("-Djboss.server.base.dir=" + baseDir);
            cmd.add("-Djboss.bind.address=127.0.0.1");
            cmd.add("-Djboss.bind.address.management=127.0.0.1");
            cmd.add("-Djboss.http.port=" + httpPort);
            cmd.add("-Djboss.https.port=" + httpsPort);
            cmd.add("-Djboss.ajp.port=" + ajpPort);
            cmd.add("-Djboss.management.http.port=" + mgmtPort);
            cmd.add("-Djboss.management.https.port=" + (mgmtPort + 3));
            cmd.add("-Djboss.txn.recovery.port=" + txnRecoveryPort);
            cmd.add("-Djboss.txn.status.port=" + txnStatusPort);

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(runtimeDir.toFile());
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.to(consoleLog.toFile()));

            Map<String, String> env = pb.environment();
            env.remove("JAVA_OPTS");
            env.remove("SECMGR");
            env.put("DEV_CHECK_DB_URL", dbUrl);
            env.put("DEV_CHECK_DB_USER", dbUser);
            env.put("DEV_CHECK_DB_PASSWORD", dbPassword);
            env.putAll(extraEnv);

            Process started = pb.start();
            Files.writeString(pidFilePath(), Long.toString(started.pid()), StandardCharsets.UTF_8);
            if (!detachDaemon) {
                this.wildflyProcess = started;
            }

            waitForHttpStartup(started, waitForReady, Duration.ofSeconds(45));
        } catch (Exception e) {
            stopWildFly();
            throw new IllegalStateException("Failed to start WildFly 35 runtime: " + sanitize(e.getMessage()), e);
        }
    }

    public void restartWildFly(Map<String, String> systemProperties) {
        stopWildFly();
        waitForPortsClosed(Duration.ofSeconds(15));
        if (isTcpPortOpen("127.0.0.1", httpPort)) {
            throw new IllegalStateException("HTTP port " + httpPort + " remained open after WildFly shutdown");
        }
        startWildFly(systemProperties);
    }

    public void stopWildFly() {
        Process proc = this.wildflyProcess;
        this.wildflyProcess = null;
        if (proc != null) {
            terminateProcessHandle(proc.toHandle());
        }

        Path pidFile = pidFilePath();
        if (Files.isRegularFile(pidFile)) {
            try {
                String rawPid = Files.readString(pidFile, StandardCharsets.UTF_8).trim();
                if (!rawPid.isEmpty()) {
                    long pid = Long.parseLong(rawPid);
                    ProcessHandle.of(pid).ifPresent(this::terminateProcessHandle);
                }
            } catch (Exception ignored) {
                // ignore stale PID file parse error
            } finally {
                try {
                    Files.deleteIfExists(pidFile);
                } catch (IOException ignored) {
                    // ignore cleanup error
                }
            }
        }
        waitForPortsClosed(Duration.ofSeconds(10));
    }

    public boolean isWildFlyRunning() {
        if (wildflyProcess != null && wildflyProcess.isAlive()) {
            return true;
        }
        Path pidFile = pidFilePath();
        if (Files.isRegularFile(pidFile)) {
            try {
                long pid = Long.parseLong(Files.readString(pidFile, StandardCharsets.UTF_8).trim());
                Optional<ProcessHandle> handle = ProcessHandle.of(pid);
                if (handle.isPresent() && handle.get().isAlive()) {
                    return true;
                }
            } catch (Exception ignored) {
                return false;
            }
        }
        return isTcpPortOpen("127.0.0.1", httpPort);
    }

    @Override
    public void close() {
        try {
            Runtime.getRuntime().removeShutdownHook(this.shutdownHook);
        } catch (IllegalStateException ignored) {
            // JVM already shutting down
        }
        stopWildFly();
    }

    private void stopInProcessWildFlyQuietly() {
        Process proc = this.wildflyProcess;
        if (proc != null && proc.isAlive()) {
            terminateProcessHandle(proc.toHandle());
        }
    }

    private void terminateProcessHandle(ProcessHandle handle) {
        if (!handle.isAlive()) {
            return;
        }
        String cmdLine = handle.info().commandLine().orElse("");
        if (!cmdLine.isEmpty() && !cmdLine.contains("jboss-modules") && !cmdLine.contains("wildfly")) {
            return;
        }
        List<ProcessHandle> descendants = handle.descendants().toList();
        handle.destroy();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (handle.isAlive() && System.nanoTime() < deadline) {
            try {
                Thread.sleep(80);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (handle.isAlive()) {
            handle.destroyForcibly();
        }
        for (ProcessHandle child : descendants) {
            if (child.isAlive()) {
                child.destroyForcibly();
            }
        }
    }

    private void deployRootWar() throws IOException {
        if (!Files.isRegularFile(warPath)) {
            throw new IllegalStateException("devcheck-server WAR not found at " + warPath
                    + ". Build devcheck-server first (`./mvnw -pl devcheck-server -am package`).");
        }
        Path deploymentsDir = runtimeDir.resolve("standalone").resolve("deployments");
        Files.createDirectories(deploymentsDir);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(deploymentsDir, "ROOT.war*")) {
            for (Path entry : stream) {
                Files.deleteIfExists(entry);
            }
        }
        Files.copy(warPath, deploymentsDir.resolve("ROOT.war"), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(deploymentsDir.resolve("ROOT.war.dodeploy"), "", StandardCharsets.UTF_8);
    }

    private void waitForHttpStartup(Process started, boolean waitForReady, Duration timeout) throws Exception {
        Path failedMarker = runtimeDir.resolve("standalone").resolve("deployments").resolve("ROOT.war.failed");
        Instant deadline = Instant.now().plus(timeout);
        URI targetUri = URI.create(baseUrl() + (waitForReady ? "/api/health/ready" : "/api/health/live"));

        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            while (Instant.now().isBefore(deadline)) {
                if (!started.isAlive()) {
                    throw new IllegalStateException("WildFly exited prematurely with code " + started.exitValue()
                            + "\nLog tail:\n" + readLogTail());
                }
                if (Files.isRegularFile(failedMarker)) {
                    String reason = Files.readString(failedMarker, StandardCharsets.UTF_8);
                    throw new IllegalStateException("ROOT.war deployment failed: " + sanitize(reason)
                            + "\nLog tail:\n" + readLogTail());
                }
                try {
                    HttpRequest req = HttpRequest.newBuilder(targetUri)
                            .timeout(Duration.ofSeconds(2))
                            .GET()
                            .build();
                    HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                    if (resp.statusCode() == 200 && resp.body() != null && resp.body().contains("\"UP\"")) {
                        return;
                    }
                } catch (IOException ignored) {
                    // Server still binding socket or deploying ROOT.war
                }
                Thread.sleep(150);
            }
        }
        throw new IllegalStateException("Timed out waiting for WildFly readiness at " + targetUri
                + "\nLog tail:\n" + readLogTail());
    }

    private void waitForPortsClosed(Duration timeout) {
        int portOffset = Math.max(0, httpPort - DEFAULT_HTTP_PORT);
        int txnRecoveryPort = 14712 + portOffset;
        int txnStatusPort = 14713 + portOffset;
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (!isTcpPortOpen("127.0.0.1", httpPort)
                    && !isTcpPortOpen("127.0.0.1", mgmtPort)
                    && !isTcpPortOpen("127.0.0.1", txnRecoveryPort)
                    && !isTcpPortOpen("127.0.0.1", txnStatusPort)) {
                return;
            }
            try {
                Thread.sleep(80);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static boolean isTcpPortOpen(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 200);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private boolean canQueryPostgres() throws SQLException {
        try (Connection conn = openDbConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() && rs.getInt(1) == 1;
        }
    }

    private void verifyPostgresOrThrow() {
        Instant deadline = Instant.now().plusSeconds(20);
        SQLException lastError = null;
        while (Instant.now().isBefore(deadline)) {
            try {
                if (canQueryPostgres()) {
                    return;
                }
            } catch (SQLException e) {
                lastError = e;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        String msg = lastError != null ? sanitize(lastError.getMessage()) : "unknown error";
        throw new IllegalStateException("PostgreSQL at " + dbUrl + " is not ready: " + msg, lastError);
    }

    private void startPostgresCompose() {
        Path composeFile = repoRoot.resolve("deploy").resolve("compose.dev.yaml");
        if (!Files.isRegularFile(composeFile)) {
            throw new IllegalStateException("Missing compose file at " + composeFile);
        }
        ProcessBuilder pb = new ProcessBuilder(
                "docker", "compose", "-f", composeFile.toString(), "up", "-d", "--wait");
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(true);
        pb.environment().put("DEV_CHECK_DB_PASSWORD", dbPassword);
        runProcessOrThrow(pb, null, "docker compose up -d --wait");
    }

    private void stopPostgresCompose(boolean purgeVolumes) {
        Path composeFile = repoRoot.resolve("deploy").resolve("compose.dev.yaml");
        if (!Files.isRegularFile(composeFile)) {
            return;
        }
        List<String> cmd = new ArrayList<>(List.of("docker", "compose", "-f", composeFile.toString()));
        if (purgeVolumes) {
            cmd.addAll(List.of("down", "-v"));
        } else {
            cmd.add("stop");
        }
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(true);
        pb.environment().put("DEV_CHECK_DB_PASSWORD", dbPassword);
        runProcessOrThrow(pb, null, purgeVolumes ? "docker compose down -v" : "docker compose stop");
    }

    private void syncContainerPasswordViaLocalSocket() {
        Path composeFile = repoRoot.resolve("deploy").resolve("compose.dev.yaml");
        if (!Files.isRegularFile(composeFile)) {
            return;
        }
        String escapedRole = dbUser.replace("\"", "\"\"");
        String escapedPw = dbPassword.replace("'", "''");
        String alterSql = "ALTER USER \"" + escapedRole + "\" WITH PASSWORD '" + escapedPw + "';\n";

        ProcessBuilder pb = new ProcessBuilder(
                "docker", "compose", "-f", composeFile.toString(),
                "exec", "-T", "postgres",
                "psql", "-v", "ON_ERROR_STOP=1", "-U", dbUser, "-d", "devcheck");
        pb.directory(repoRoot.toFile());
        pb.redirectErrorStream(true);
        pb.environment().put("DEV_CHECK_DB_PASSWORD", dbPassword);
        runProcessOrThrow(pb, alterSql, "psql password sync");
    }

    private void runProcessOrThrow(ProcessBuilder pb, String stdinText, String description) {
        try {
            Process proc = pb.start();
            if (stdinText != null) {
                try (OutputStream out = proc.getOutputStream()) {
                    out.write(stdinText.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            }
            String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean exited = proc.waitFor(90, TimeUnit.SECONDS);
            if (!exited) {
                proc.destroyForcibly();
                throw new IllegalStateException("Timed out executing " + description);
            }
            if (proc.exitValue() != 0) {
                throw new IllegalStateException(description + " failed (exit " + proc.exitValue() + "): "
                        + sanitize(output));
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("Failed executing " + description + ": " + sanitize(e.getMessage()), e);
        }
    }

    private String readLogTail() {
        Path logFile = serverLogPath();
        if (!Files.isRegularFile(logFile)) {
            Path consoleLog = runtimeDir.resolve("standalone").resolve("log").resolve("console.log");
            logFile = Files.isRegularFile(consoleLog) ? consoleLog : null;
        }
        if (logFile == null) {
            return "<no server.log produced>";
        }
        try {
            List<String> lines = Files.readAllLines(logFile, StandardCharsets.UTF_8);
            int from = Math.max(0, lines.size() - 60);
            return sanitize(String.join("\n", lines.subList(from, lines.size())));
        } catch (IOException e) {
            return "<unable to read log: " + sanitize(e.getMessage()) + ">";
        }
    }

    private String sanitize(String raw) {
        if (raw == null) {
            return "";
        }
        if (dbPassword != null && !dbPassword.isEmpty()) {
            return raw.replace(dbPassword, "[REDACTED]");
        }
        return raw;
    }

    private static String resolveDbPassword() {
        String envPw = System.getenv("DEV_CHECK_DB_PASSWORD");
        if (envPw != null && !envPw.isBlank()) {
            return envPw.trim();
        }
        String propPw = System.getProperty("devcheck.db.password");
        if (propPw != null && !propPw.isBlank()) {
            return propPw.trim();
        }
        try {
            if (Files.isRegularFile(EPHEMERAL_ENV_FILE)) {
                for (String line : Files.readAllLines(EPHEMERAL_ENV_FILE, StandardCharsets.UTF_8)) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("DEV_CHECK_DB_PASSWORD=")) {
                        String val = trimmed.substring("DEV_CHECK_DB_PASSWORD=".length()).trim();
                        if (!val.isEmpty()) {
                            return val;
                        }
                    }
                }
            }
            byte[] bytes = new byte[16];
            new SecureRandom().nextBytes(bytes);
            StringBuilder hex = new StringBuilder(32);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            String generated = hex.toString();
            try {
                Files.writeString(EPHEMERAL_ENV_FILE, "DEV_CHECK_DB_PASSWORD=" + generated + "\n",
                        StandardCharsets.UTF_8);
                Files.setPosixFilePermissions(EPHEMERAL_ENV_FILE,
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException | IOException ignored) {
                // Non-POSIX filesystem or /tmp unavailable; keep ephemeral secret in-memory only
            }
            return generated;
        } catch (IOException e) {
            throw new IllegalStateException("Unable to initialize ephemeral DEV_CHECK_DB_PASSWORD", e);
        }
    }

    private static Path resolveJavaExecutable() {
        String javaHome = System.getenv("JAVA_HOME");
        if (javaHome == null || javaHome.isBlank()) {
            javaHome = System.getProperty("java.home");
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path bin = Path.of(javaHome, "bin", windows ? "java.exe" : "java");
        if (!Files.isExecutable(bin)) {
            throw new IllegalStateException("Java executable not found at " + bin);
        }
        return bin;
    }

    private static Path resolveDefaultRepoRoot() {
        String prop = System.getProperty("devcheck.it.repo.root");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop).toAbsolutePath().normalize();
        }
        Path cursor = Path.of("").toAbsolutePath().normalize();
        while (cursor != null) {
            if (Files.isRegularFile(cursor.resolve("deploy").resolve("compose.dev.yaml"))
                    && Files.isRegularFile(cursor.resolve("pom.xml"))) {
                return cursor;
            }
            cursor = cursor.getParent();
        }
        throw new IllegalStateException("Cannot locate DevCheck repository root from working directory");
    }

    private static Path resolveDefaultRuntimeDir(Path repoRoot) {
        String prop = System.getProperty("devcheck.it.runtime.dir");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop).toAbsolutePath().normalize();
        }
        return repoRoot.resolve("devcheck-it").resolve("target").resolve("wildfly-runtime");
    }

    private static Path resolveWildFlyDist(Path repoRoot) {
        String prop = System.getProperty("devcheck.it.wildfly.dist");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop).toAbsolutePath().normalize();
        }
        Path unpackRoot = repoRoot.resolve("devcheck-it").resolve("target").resolve("wildfly-dist");
        if (Files.isDirectory(unpackRoot)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(unpackRoot, "wildfly-*")) {
                for (Path candidate : ds) {
                    if (Files.isRegularFile(candidate.resolve("jboss-modules.jar"))) {
                        return candidate;
                    }
                }
            } catch (IOException ignored) {
                // fall back to default expected folder name
            }
        }
        return unpackRoot.resolve("wildfly-35.0.1.Final");
    }

    private static Path resolveDriverJar(Path repoRoot) {
        String prop = System.getProperty("devcheck.it.driver.jar");
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop).toAbsolutePath().normalize();
        }
        return repoRoot.resolve("devcheck-it").resolve("target").resolve("drivers").resolve("postgresql.jar");
    }

    private static Path resolveWarPath(Path repoRoot) {
        String prop = System.getProperty("devcheck.it.war.path");
        if (prop != null && !prop.isBlank() && Files.isRegularFile(Path.of(prop))) {
            return Path.of(prop).toAbsolutePath().normalize();
        }
        Path copiedWar = repoRoot.resolve("devcheck-it").resolve("target")
                .resolve("deployments").resolve("ROOT.war");
        if (Files.isRegularFile(copiedWar)) {
            return copiedWar;
        }
        Path serverTarget = repoRoot.resolve("devcheck-server").resolve("target");
        if (Files.isDirectory(serverTarget)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(serverTarget, "*.war")) {
                for (Path war : ds) {
                    return war.toAbsolutePath().normalize();
                }
            } catch (IOException ignored) {
                // fall through
            }
        }
        return copiedWar;
    }

    private static String readSetting(String sysProp, String envName, String defaultValue) {
        String p = System.getProperty(sysProp);
        if (p != null && !p.isBlank()) {
            return p.trim();
        }
        String e = System.getenv(envName);
        if (e != null && !e.isBlank()) {
            return e.trim();
        }
        return defaultValue;
    }

    private static void deleteDirectoryIfExists(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    /**
     * Standalone CLI entry point for manual/scripted runtime lifecycle management:
     * {@code start [--test-handlers] | stop [--with-db] [--purge-db] | restart [--test-handlers] | status | clean}.
     */
    public static void main(String[] args) throws Exception {
        String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        boolean testHandlers = hasFlag(args, "--test-handlers");
        boolean withDb = hasFlag(args, "--with-db");
        boolean purgeDb = hasFlag(args, "--purge-db");

        DevCheckRuntimeHarness harness = new DevCheckRuntimeHarness();
        Map<String, String> sysProps = new LinkedHashMap<>();
        if (testHandlers) {
            sysProps.put("devcheck.test.handlers", "enabled");
        }

        switch (action) {
            case "start" -> {
                harness.ensurePostgresReady();
                harness.startWildFly(sysProps, Map.of(), true, true);
                System.out.println("DevCheck WildFly 35 + PostgreSQL 16 started: " + harness.baseUrl()
                        + " (testHandlers=" + testHandlers + ")");
            }
            case "restart" -> {
                harness.ensurePostgresReady();
                harness.stopWildFly();
                harness.startWildFly(sysProps, Map.of(), true, true);
                System.out.println("DevCheck WildFly 35 restarted: " + harness.baseUrl()
                        + " (testHandlers=" + testHandlers + ")");
            }
            case "stop" -> {
                harness.stopWildFly();
                if (purgeDb) {
                    harness.stopPostgresCompose(true);
                } else if (withDb) {
                    harness.stopPostgresCompose(false);
                }
                System.out.println("DevCheck WildFly 35 stopped (withDb=" + (withDb || purgeDb)
                        + ", purgeDb=" + purgeDb + ")");
            }
            case "clean" -> {
                harness.stopWildFly();
                if (purgeDb) {
                    harness.stopPostgresCompose(true);
                } else if (withDb) {
                    harness.stopPostgresCompose(false);
                }
                deleteDirectoryIfExists(harness.runtimeDir());
                System.out.println("DevCheck WildFly runtime cleaned: " + harness.runtimeDir());
            }
            case "status" -> {
                boolean dbOk;
                try {
                    dbOk = harness.canQueryPostgres();
                } catch (SQLException e) {
                    dbOk = false;
                }
                boolean wfUp = harness.isWildFlyRunning();
                String liveBody = queryEndpointQuietly(harness.baseUrl() + "/api/health/live");
                String readyBody = queryEndpointQuietly(harness.baseUrl() + "/api/health/ready");
                System.out.println("PostgreSQL (" + harness.dbUrl() + "): " + (dbOk ? "READY" : "DOWN"));
                System.out.println("WildFly (" + harness.baseUrl() + "): " + (wfUp ? "RUNNING" : "STOPPED"));
                System.out.println("  /api/health/live  -> " + liveBody);
                System.out.println("  /api/health/ready -> " + readyBody);
            }
            default -> {
                System.err.println("Usage: DevCheckRuntimeHarness <start|stop|restart|status|clean> "
                        + "[--test-handlers] [--with-db] [--purge-db]");
                System.exit(2);
            }
        }
    }

    private static boolean hasFlag(String[] args, String flag) {
        for (String arg : args) {
            if (flag.equalsIgnoreCase(arg)) {
                return true;
            }
        }
        return false;
    }

    private static String queryEndpointQuietly(String url) {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            return "HTTP " + resp.statusCode() + " " + resp.body();
        } catch (Exception e) {
            return "UNREACHABLE";
        }
    }
}
