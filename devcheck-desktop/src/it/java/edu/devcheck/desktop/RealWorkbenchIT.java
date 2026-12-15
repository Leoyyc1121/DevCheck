package edu.devcheck.desktop;

import com.sun.net.httpserver.HttpServer;
import edu.devcheck.it.env.DevCheckRuntimeHarness;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Isolated JVM: a second JavaFX startup in the fixture JVM is unsupported. */
class RealWorkbenchIT {
    @Test void realWorkflow(@TempDir Path project) throws Exception {
        System.setProperty("dc.real", "true");
        System.setProperty("dc.draft.registered", "true");
        var calls = new AtomicInteger();
        var model = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/chat/completions", exchange -> {
            try (exchange) {
                var json = Api.JSON;
                var request = json.readTree(exchange.getRequestBody());
                var data = json.readTree(request.at("/messages/1/content").asText());
                var draft = Map.of("acId", "AC-PRICE-01", "snapshotId", data.path("snapshotId").asText(),
                        "relativeTestPath", "src/test/java/demo/PriceTest.java",
                        "sourceRefs", List.of(data.at("/sources/0/sourceId").asText()),
                        "code", "package demo; import org.junit.jupiter.api.Test; class PriceTest { "
                                + "@Test void rejectsNegative() { org.junit.jupiter.api.Assertions.assertThrows("
                                + "IllegalArgumentException.class, () -> new Price(-1)); } }");
                byte[] body = json.writeValueAsBytes(Map.of("choices", List.of(Map.of("message",
                        Map.of("content", json.writeValueAsString(draft))))));
                calls.incrementAndGet();
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        model.start();
        try (var server = new DevCheckRuntimeHarness()) {
            server.ensurePostgresReady();
            server.startWildFly(Map.of("devcheck.test.modelPort", String.valueOf(model.getAddress().getPort())));
            WorkbenchIT.start();
            var flow = new WorkbenchIT();
            flow.dir = project;
            try {
                flow.workflow();
                assertEquals(1, calls.get(), "cancelled request must not reach the model");
            } finally {
                flow.close();
                WorkbenchIT.finish();
            }
        } finally {
            model.stop(0);
        }
    }
}
