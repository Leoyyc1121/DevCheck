package edu.devcheck.contracts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
        addGitScenarios(routes);
        return routes;
    }

    // Project the exact DEV-006 requests into both endpoints, without keeping copies of the facts.
    private static void addGitScenarios(List<Route> routes) throws IOException {
        for (String scenario : List.of("gitSuccess", "gitEmpty", "gitDegraded", "gitLegacy")) {
            String file = scenario.equals("gitEmpty") ? "empty-change-job-request.json" : "change-job-request.json";
            ObjectNode report;
            try (var input = Objects.requireNonNull(FixtureServer.class.getResourceAsStream("/git/" + file))) {
                report = (ObjectNode) JSON.readTree(input);
            }
            report.remove("idempotencyKey");
            report.put("reportId", "report-" + scenario);
            var checks = report.putArray("suggestedChecks");
            switch (scenario) {
                case "gitSuccess" -> {
                    report.put("suggestionStatus", "AVAILABLE");
                    // This check is synthetic. The citation IDs belong to the frozen rename and import.
                    var check = checks.addObject();
                    check.put("text", "Compile CouponCheckout after the rename and run the coupon tests.");
                    check.put("reason", "CouponCheckout still imports demo.legacy.LegacyCoupon.");
                    check.putArray("changeIds").add("chg-c24e141ea54a");
                    check.putArray("possibleImpactIds").add("imp-539785c7791f");
                    check.putArray("sourceRefs").add("src-14e91f5de56cd0ef").add("src-b88ce01e0bbda996");
                }
                case "gitEmpty" -> report.put("suggestionStatus", "NOT_REQUESTED")
                        .put("suggestionReason", "No net changes.");
                case "gitDegraded" -> report.put("suggestionStatus", "UNAVAILABLE")
                        .put("suggestionReason", "Model timeout. Git facts are still available.");
                case "gitLegacy" -> report.remove(List.of("sources", "criteria"));
            }
            var job = JSON.createObjectNode().put("jobId", "job-" + scenario).put("kind", "CHANGE")
                    .put("status", "SUCCEEDED");
            job.set("changeReport", report);
            for (Route route : routes) {
                if (!"GET".equals(route.method())) continue;
                JsonNode body = switch (route.path()) {
                    case "/api/jobs/{jobId}" -> job;
                    case "/api/projects/{projectId}/change-reports" -> JSON.createArrayNode().add(report);
                    default -> null;
                };
                if (body != null) {
                    ((ObjectNode) route.scenarios()).putObject(scenario).put("status", 200).set("body", body);
                }
            }
        }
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
