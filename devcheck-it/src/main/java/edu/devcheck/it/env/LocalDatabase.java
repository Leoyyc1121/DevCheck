package edu.devcheck.it.env;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** External PostgreSQL or a loopback-only Docker instance with an independent, persistent volume. */
final class LocalDatabase implements AutoCloseable {
    private static final String VOLUME = "devcheck-desktop-data";
    private static final String CONTAINER = "devcheck-desktop-postgres";
    private static final int PORT = 55433;
    final String url;
    final String user;
    final String password;
    private final List<String> docker;
    private String ownedId;
    private Process keepAlive;
    private Thread shutdown;

    private LocalDatabase(String url, String user, String password, List<String> docker) {
        this.url = url;
        this.user = user;
        this.password = password;
        this.docker = docker;
    }

    static LocalDatabase open(Path home, Map<String,String> env) throws Exception {
        if (env.keySet().stream().anyMatch(key -> key.startsWith("DEV_CHECK_DB_"))) {
            String password = env.getOrDefault("DEV_CHECK_DB_PASSWORD", "");
            if (password.isBlank()) throw new IOException("External PostgreSQL needs DEV_CHECK_DB_PASSWORD.");
            String url = env.getOrDefault("DEV_CHECK_DB_URL",
                    "jdbc:postgresql://127.0.0.1:" + env.getOrDefault("DEV_CHECK_DB_PORT","55432") + "/devcheck");
            if (!url.startsWith("jdbc:postgresql://") || url.toLowerCase(Locale.ROOT).contains("password="))
                throw new IOException("Use a PostgreSQL JDBC URL without credentials and set DEV_CHECK_DB_PASSWORD.");
            System.out.println("Using configured PostgreSQL. Docker will not be started.");
            return new LocalDatabase(url, env.getOrDefault("DEV_CHECK_DB_USER","devcheck"), password, List.of());
        }
        var docker = detectDocker();
        String url = "jdbc:postgresql://127.0.0.1:" + PORT + "/devcheck";
        boolean exists = run(docker, null, 15, "volume","ls","--quiet","--filter","name=^"+VOLUME+"$")
                .lines().anyMatch(VOLUME::equals);
        LocalDatabase db = new LocalDatabase(url, "devcheck", localPassword(home, exists), docker);
        try {
            db.start();
            return db;
        } catch (Exception e) {
            db.close();
            throw e;
        }
    }

    static String localPassword(Path home, boolean volumeExists) throws IOException {
        Path key = home.resolve("desktop-db.key");
        if (!Files.exists(key, LinkOption.NOFOLLOW_LINKS)) {
            if (volumeExists) throw new IOException("Existing DevCheck data found. Restore ~/.devcheck/desktop-db.key "
                    + "for this Docker volume. No data or password has been reset.");
            if (Files.getFileStore(home).supportsFileAttributeView("posix")) {
                Files.createFile(key, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            } else {
                Files.createFile(key);
                var acl = Files.getFileAttributeView(key, AclFileAttributeView.class);
                if (acl == null) throw new IOException("Cannot protect the local database key. Configure external PostgreSQL.");
                acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(acl.getOwner())
                        .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
            }
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            Files.writeString(key, HexFormat.of().formatHex(bytes), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        }
        if (!Files.isRegularFile(key, LinkOption.NOFOLLOW_LINKS) || Files.size(key) != 64)
            throw new IOException("Invalid ~/.devcheck/desktop-db.key. Restore the original database key.");
        String value = Files.readString(key);
        if (!value.matches("[a-f0-9]{64}")) throw new IOException("Invalid local database key.");
        return value;
    }

    private static List<String> detectDocker() throws IOException, InterruptedException {
        var candidates = new ArrayList<List<String>>();
        candidates.add(List.of("docker"));
        if (DevCheckLauncher.WINDOWS) {
            candidates.add(List.of("wsl.exe","--exec","docker"));
            candidates.add(List.of("wsl.exe","--user","root","--exec","/usr/bin/docker"));
        }
        for (var candidate : candidates) {
            try {
                String version = run(candidate, null, 15, "info", "--format", "{{.ServerVersion}}");
                if (!version.isBlank()) {
                    System.out.println("Docker ready (" + (candidate.size()==1 ? "native" : "WSL") + ").");
                    return candidate;
                }
            } catch (IOException unavailable) {
                // Try the next supported Docker engine connection.
            }
        }
        throw new IOException("Docker is unavailable. Start Docker Desktop/Engine or configure DEV_CHECK_DB_URL, "
                + "DEV_CHECK_DB_USER and DEV_CHECK_DB_PASSWORD for an existing PostgreSQL.");
    }

    private void start() throws Exception {
        String existing = run(docker,null,15,"ps","-q","--no-trunc","--filter","name=^/"+CONTAINER+"$",
                "--filter","label=devcheck.launcher=1");
        if (existing.isEmpty()) {
            if (DevCheckLauncher.listening(PORT)) throw new IOException("Port 55433 is busy. "
                    + "Free it or configure an external PostgreSQL.");
            System.out.println("Starting PostgreSQL 16. The first run may download the image.");
            String id = run(docker,password,300,"run","--rm","-d","--name",CONTAINER,
                    "--label","devcheck.launcher=1","-p","127.0.0.1:"+PORT+":5432",
                    "-v",VOLUME+":/var/lib/postgresql/data","-e","POSTGRES_DB=devcheck",
                    "-e","POSTGRES_USER=devcheck","-e","POSTGRES_PASSWORD","postgres:16");
            if (!id.matches("[0-9a-f]{64}")) throw new IOException("Docker did not return a valid container ID.");
            ownedId = id;
            shutdown = new Thread(this::stop, "devcheck-postgres-stop");
            Runtime.getRuntime().addShutdownHook(shutdown);
            existing = id;
        }
        if (docker.size()>1) {
            // Keep the WSL VM active while the Windows desktop is open.
            keepAlive = command(docker,"wait",existing).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        }
    }

    private static ProcessBuilder command(List<String> docker, String... args) {
        var list = new ArrayList<>(docker);
        list.addAll(List.of(args));
        var command = new ProcessBuilder(list);
        DevCheckLauncher.clearModelEnvironment(command.environment());
        return command;
    }

    private static String run(List<String> docker, String password, int timeout, String... args)
            throws IOException, InterruptedException {
        var pb = command(docker,args);
        if (password != null) {
            pb.environment().put("POSTGRES_PASSWORD",password);
            if (docker.size()>1) pb.environment().merge("WSLENV","POSTGRES_PASSWORD/u",(a,b)->a+":"+b);
        }
        pb.redirectError("info".equals(args[0]) ? ProcessBuilder.Redirect.DISCARD : ProcessBuilder.Redirect.INHERIT);
        var proc = pb.start();
        try {
            if (!proc.waitFor(timeout, TimeUnit.SECONDS) || proc.exitValue()!=0)
                throw new IOException("Docker " + args[0] + " failed. Check engine, network and container permissions.");
            return new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
        } finally {
            if (proc.isAlive()) proc.destroyForcibly();
        }
    }

    private synchronized void stop() {
        if (ownedId != null) {
            try {
                run(docker,null,30,"stop",ownedId);
                ownedId = null;
            } catch (Exception e) {
                System.err.println("Could not stop the PostgreSQL container. Check " + CONTAINER + ".");
            }
        }
        if (keepAlive != null) keepAlive.destroy();
    }

    @Override public void close() {
        stop();
        if (shutdown != null) {
            try { Runtime.getRuntime().removeShutdownHook(shutdown); }
            catch (IllegalStateException ignored) { /* JVM shutdown */ }
        }
    }
}
