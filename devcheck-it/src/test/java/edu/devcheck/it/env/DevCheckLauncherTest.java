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
}
