package edu.devcheck.contracts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Pattern;

/** Read-only, loopback HTTP fixture for parallel desktop and backend development. */
public final class FixtureServer {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SCENARIO_HEADER = "X-DevCheck-Fixture";

    private FixtureServer() {
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.getInteger("devcheck.fixture.port", 18080);
        HttpServer server = start(port);
        try {
            System.out.println("DevCheck FIXTURE (synthetic) http://127.0.0.1:" + server.getAddress().getPort());
            new CountDownLatch(1).await();
        } finally {
            server.stop(0);
        }
    }

    public static HttpServer start(int port) throws IOException {
        List<Route> routes = loadRoutes();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", exchange -> respond(exchange, routes));
        server.start();
        return server;
    }

    private static List<Route> loadRoutes() throws IOException {
        List<Route> routes = new ArrayList<>();
        try (InputStream input = Objects.requireNonNull(
                FixtureServer.class.getResourceAsStream("/http-fixtures.json"))) {
            for (JsonNode definition : JSON.readTree(input)) {
                routes.add(new Route(
                        definition.path("method").asText(),
                        definition.path("path").asText(),
                        definition.path("defaultResponse"),
                        definition.path("scenarios")));
            }
        }
        return routes;
    }

    private static void respond(HttpExchange exchange, List<Route> routes) throws IOException {
        try (exchange) {
            exchange.getResponseHeaders().set("X-DevCheck-Mode", "FIXTURE");
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            String scenario = exchange.getRequestHeaders().getFirst(SCENARIO_HEADER);
            for (Route route : routes) {
                if (!route.matches(method, path)) {
                    continue;
                }
                JsonNode result = (scenario == null || scenario.isBlank())
                        ? route.defaultResponse() : route.scenarios().get(scenario);
                if (result == null) {
                    send(exchange, 400, error("INVALID_INPUT", "Unknown fixture scenario"));
                    return;
                }
                send(exchange, result.path("status").asInt(), result.path("body"));
                return;
            }
            send(exchange, 404, error("NOT_FOUND", "Unknown fixture route"));
        }
    }

    private static Map<String, String> error(String code, String message) {
        return Map.of("code", code, "message", message, "requestId", "fixture");
    }

    private static void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] payload = JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, payload.length);
        exchange.getResponseBody().write(payload);
    }

    private record Route(String method, String path, JsonNode defaultResponse, JsonNode scenarios) {
        boolean matches(String requestMethod, String requestPath) {
            if (!method.equals(requestMethod)) {
                return false;
            }
            String[] expected = path.split("/", -1);
            String[] actual = requestPath.split("/", -1);
            if (expected.length != actual.length) {
                return false;
            }
            for (int i = 0; i < expected.length; i++) {
                String segment = expected[i];
                if (segment.startsWith("{") && segment.endsWith("}")) {
                    if (!Pattern.matches("[A-Za-z0-9._-]+", actual[i])) {
                        return false;
                    }
                } else if (!segment.equals(actual[i])) {
                    return false;
                }
            }
            return true;
        }
    }
}
