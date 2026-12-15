package edu.devcheck.ai;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ProviderBoundaryTest {
    @Test void rejectsInvalidDestinationsBeforeSending() {
        assertThrows(IllegalArgumentException.class, () -> new ChatClient(null));
        assertThrows(IllegalArgumentException.class, () -> new ChatClient("a\nb"));
        for (int port : List.of(0, 65536))
            assertThrows(IllegalArgumentException.class, () -> ChatClient.localTest(port));
    }

    @Test void neverExposeEchoedCredentialsOrOversizedReplies() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var reply = new AtomicReference<String>();
        server.createContext("/chat/completions", request -> {
            try (request) {
                request.getRequestBody().readAllBytes();
                var bytes = reply.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                request.sendResponseHeaders(200, bytes.length);
                request.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var client = ChatClient.localTest(server.getAddress().getPort());
            var frame = "{\"choices\":[{\"message\":{\"content\":\"%s\"}}]}";
            for (var body : List.of("{}", frame.formatted("test-only"), frame.formatted("x".repeat(270000)))) {
                reply.set(body);
                var error = assertThrows(IOException.class,
                        () -> client.generate("a", "b", Instant.now().plusSeconds(5)));
                assertFalse(error.getMessage().contains("test-only"));
            }
            reply.set(frame.formatted("ok"));
            assertEquals("ok", client.generate("a", "b", Instant.now().plusSeconds(5)));
        } finally {
            server.stop(0);
        }
    }

    @Test void rejectAmbiguousOrNonRunnableUnits() {
        String path = "src/test/java/PriceTest.java";
        String code = "class PriceTest { @org.junit.jupiter.api.Test void check() {} }";
        for (var malformed : List.of(code + code, code.replace("class", "interface"),
                code.replace("void", "String"), code.replace("{}", ";"),
                code.replace("org.junit.jupiter.api.", ""), "package demo; " + code))
            assertFalse(JUnitDraft.valid(path, malformed), malformed);
        assertFalse(JUnitDraft.valid("src/test/java/" + "X".repeat(405) + "Test.java", code));
        for (var type : List.of("TestPrice", "PriceTests", "PriceTestCase"))
            assertTrue(JUnitDraft.valid("src/test/java/" + type + ".java",
                    "import static org.junit.jupiter.api.Assertions.*; class Helper {} "
                    + code.replace("class PriceTest", "class " + type)));
    }
}
