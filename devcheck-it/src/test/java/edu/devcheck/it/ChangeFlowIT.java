package edu.devcheck.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import edu.devcheck.contracts.ModelSession;
import edu.devcheck.it.env.DevCheckRuntimeHarness;
import edu.devcheck.it.support.ItHttpClient;
import edu.devcheck.it.support.PostgresInspector;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ChangeFlowIT {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TEMPLATE = "/api/projects/{projectId}";
    private static final Map<String,String> CONSENT = Map.of("X-DevCheck-Model-Mode", "backend",
            "X-DevCheck-Model-Profile", "deepseek-flash");

    private static ObjectNode fixture(String file) throws Exception {
        return (ObjectNode) JSON.readTree(Path.of(System.getProperty("devcheck.it.repo.root"), "fixtures/git", file).toFile());
    }

    private static JsonNode finish(ItHttpClient http, String id) {
        var job = http.pollJobUntilTerminal(id, Duration.ofSeconds(30));
        assertEquals("SUCCEEDED", job.path("status").asText(), job.toString());
        return job.path("changeReport");
    }

    @Test void changeHistoryAndScopedAdvice() throws Exception {
        var request = fixture("change-job-request.json");
        var empty = fixture("empty-change-job-request.json");
        var count = new AtomicInteger();
        var received = new AtomicReference<JsonNode>();
        var response = new AtomicReference<String>();
        var host = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        host.createContext("/chat/completions", exchange -> {
            try (exchange) {
                count.incrementAndGet();
                var msg = JSON.readTree(exchange.getRequestBody()).at("/messages/1/content").textValue();
                received.set(JSON.readTree(msg));
                if (response.get() == null) {
                    try { Thread.sleep(2600); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    return;
                }
                byte[] bytes = JSON.writeValueAsBytes(Map.of("choices", List.of(Map.of("message",
                        Map.of("content", response.get())))));
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        host.start();
        try (var harness = new DevCheckRuntimeHarness()) {
            harness.ensurePostgresReady();
            var properties = Map.of("devcheck.test.modelPort",Integer.toString(host.getAddress().getPort()));
            String sessionSecret = ModelSession.nonce();
            var session = new ModelSession(sessionSecret);
            harness.startWildFly(properties, Map.of(ModelSession.ENV,sessionSecret),true,false);
            try (var http = new ItHttpClient(harness.baseUrl())) {
                var db = new PostgresInspector(harness);
                var project = http.postJson("/api/projects","/api/projects",
                        Map.of("name","changes-"+UUID.randomUUID()),201).path("projectId").asText();
                String path = "/api/projects/"+project, url = path+"/change-jobs", schema = TEMPLATE+"/change-jobs";
                http.postJson(path+"/criteria",TEMPLATE+"/criteria",
                        Map.of("acId","AC-PRICE-01","text","Check the original price limit","expectedRevision",0,
                                "selectedPaths",List.of("src/main/java/demo/Price.java")),201);

                var emptyJob=http.postJson(url,schema,empty,CONSENT,202);
                var emptyReport=finish(http,emptyJob.path("jobId").asText());
                assertEquals("NOT_REQUESTED",emptyReport.path("suggestionStatus").asText());
                assertTrue(emptyReport.path("suggestedChecks").isEmpty());
                var noAuth = request.deepCopy().put("idempotencyKey","no-consent");
                var noAuthId = http.postJson(url,schema,noAuth,202).path("jobId").asText();
                assertEquals("NOT_REQUESTED",finish(http,noAuthId).path("suggestionStatus").asText());
                assertEquals(0,count.get());

                var invalid=request.deepCopy();
                ((ObjectNode)invalid.at("/impacts/0")).withArray("changeIds").add("other-change");
                http.postJson(url,schema,invalid,CONSENT,400);
                invalid=request.deepCopy();
                ((ObjectNode)invalid.at("/changes/1")).withArray("sourceRefs").add("unknown-source");
                http.postJson(url,schema,invalid,CONSENT,400);
                invalid=request.deepCopy();
                ((ObjectNode)invalid.at("/changes/1")).putArray("sourceRefs")
                        .add(request.at("/changes/2/sourceRefs/0").asText());
                http.postJson(url,schema,invalid,CONSENT,400);
                invalid=request.deepCopy();
                ((ObjectNode)invalid.at("/impacts/0")).putArray("sourceRefs")
                        .add(request.at("/impacts/1/sourceRefs/0").asText());
                http.postJson(url,schema,invalid,CONSENT,400);
                invalid=request.deepCopy();
                for (var source:invalid.path("sources"))
                    if (source.path("sourceId").equals(invalid.at("/changes/1/sourceRefs/0")))
                        ((ObjectNode)source).put("side","WORKTREE");
                http.postJson(url,schema,invalid,CONSENT,400);
                assertEquals(0,count.get());

                var change=request.at("/changes/2");
                var impact=request.at("/impacts/0");
                var source=change.at("/sourceRefs/0").asText();
                var answer=JSON.writeValueAsString(Map.of("suggestedChecks",List.of(Map.of(
                        "text","Check coupon imports after the rename.", "reason","Callers may use the old name.",
                        "changeIds",List.of(change.path("changeId").asText()),
                        "possibleImpactIds",List.of(impact.path("impactId").asText()),
                        "sourceRefs",List.of(source,impact.at("/sourceRefs/0").asText())))));
                response.set(answer);
                String id=http.postJson(url,schema,request,CONSENT,202).path("jobId").asText();
                var report=finish(http,id);
                assertEquals("AVAILABLE", report.path("suggestionStatus").asText(),report.toString());
                assertEquals(JSON.readTree(answer).get("suggestedChecks"),report.get("suggestedChecks"));
                for (String key: List.of("changes","impacts","criteria","sources","workingTreeSnapshotId","baselineCommitSha"))
                    assertEquals(request.get(key),report.get(key),key);
                assertEquals(6,received.get().path("changes").size());
                assertEquals(4,received.get().path("possibleImpacts").size());
                var hint=received.get().at("/citationOptions/0");
                assertEquals(impact.path("changeIds"),hint.get("changeIds"));
                assertEquals(impact.get("impactId"),hint.at("/possibleImpactIds/0"));
                var expectedRefs=JSON.createArrayNode().addAll((com.fasterxml.jackson.databind.node.ArrayNode)impact.get("sourceRefs"))
                        .addAll((com.fasterxml.jackson.databind.node.ArrayNode)change.get("sourceRefs"));
                assertEquals(expectedRefs,hint.get("sourceRefs"));
                assertEquals("Check the original price limit",received.get().at("/criteria/0/text").asText());
                assertFalse(received.get().has("idempotencyKey"));
                assertEquals(0,db.countDraftsForJob(id));
                assertEquals(1,db.countChangeReportsForJob(id));
                assertEquals(1,db.countRows("SELECT COUNT(*) FROM change_reports WHERE job_id=? AND suggestion_status='AVAILABLE' AND model_name='deepseek-flash'",id));
                assertEquals(id,http.postJson(url,schema,request,CONSENT,202).path("jobId").asText());
                assertEquals(1,count.get());

                var changed=request.deepCopy().put("workingTreeSnapshotId","later");
                http.postJson(url,schema,changed,CONSENT,409);
                http.postJson(path+"/criteria",TEMPLATE+"/criteria",
                        Map.of("acId","AC-PRICE-01","text","New price limit","expectedRevision",1,
                                "selectedPaths",List.of("src/main/java/demo/Price.java")),201);
                changed.withArray("sources").addObject().put("sourceId","not-sent").put("path","other.java")
                        .put("startLine",1).put("text","unrelated content");
                response.set(answer.replace(source,"not-sent"));
                changed.put("idempotencyKey","later");
                var later=finish(http,http.postJson(url,schema,changed,CONSENT,202).path("jobId").asText());
                assertEquals("UNAVAILABLE",later.path("suggestionStatus").asText());
                assertEquals("INVALID_SUGGESTION",later.path("suggestionReason").asText());
                assertFalse(received.get().toString().contains("not-sent"));
                assertEquals(changed.get("sources"),later.get("sources"));
                assertTrue(later.path("suggestedChecks").isEmpty());
                assertEquals(request.get("changes"),later.get("changes"));
                assertEquals("Check the original price limit",received.get().at("/criteria/0/text").asText());

                response.set(answer);
                var sessionJob = request.deepCopy().put("workingTreeSnapshotId","session-tree")
                        .put("idempotencyKey","session-auth");
                String marker = "synthetic-" + UUID.randomUUID();
                var sessionHeaders = Map.of("X-DevCheck-Model-Mode","session",
                        "X-DevCheck-Model-Profile","deepseek-flash","X-DevCheck-Model-Key",
                        session.seal(project+"/change-jobs:"+JSON.writeValueAsString(sessionJob),marker));
                var ok = finish(http,http.postJson(url,schema,sessionJob,sessionHeaders,202).path("jobId").asText());
                assertEquals("AVAILABLE",ok.path("suggestionStatus").asText());
                assertFalse(ok.toString().contains(marker));
                assertFalse(received.get().toString().contains(marker));
                sessionJob.put("idempotencyKey","wrong-binding");
                var bad = finish(http,http.postJson(url,schema,sessionJob,sessionHeaders,202).path("jobId").asText());
                assertEquals("MODEL_AUTH_UNAVAILABLE",bad.path("suggestionReason").asText());
                assertEquals(request.get("changes"),bad.get("changes"));
                assertEquals(3,count.get());

                // Replay the reversed direction from the live checkout demo, with two valid source IDs.
                var shipping=request.deepCopy().put("workingTreeSnapshotId","shipping-tree")
                        .put("idempotencyKey","shipping-boundary");
                shipping.putArray("impacts");
                shipping.putArray("criteria");
                String file="src/main/java/eval/Shipping.java";
                var delta=shipping.putArray("changes").addObject().put("changeId","chg-shipping")
                        .put("path",file).put("type","MODIFIED");
                delta.putArray("layers").add("UNSTAGED");
                delta.putArray("sourceRefs").add("src-worktree").add("src-base");
                var snippets=shipping.putArray("sources");
                snippets.addObject().put("path",file).put("sourceId","src-worktree").put("side","WORKTREE")
                        .put("startLine",1).put("text","if (total > 5000) {");
                snippets.addObject().put("path",file).put("sourceId","src-base").put("side","BASELINE")
                        .put("startLine",1).put("text","if (total >= 5000) {");
                response.set("""
                        {"suggestedChecks":[{"text":"Check the shipping fee at 5000.",
                        "reason":"The threshold comparison changed from exclusive to inclusive.",
                        "sourceRefs":["src-base","src-worktree"],"changeIds":["chg-shipping"],"possibleImpactIds":[]}]}
                        """);
                var shippingId=http.postJson(url,schema,shipping,CONSENT,202).path("jobId").asText();
                var blocked=finish(http,shippingId);
                assertEquals("UNAVAILABLE",blocked.path("suggestionStatus").asText());
                assertEquals("UNVERIFIED_DIRECTION",blocked.path("suggestionReason").asText());
                assertTrue(blocked.path("suggestedChecks").isEmpty());
                assertEquals(shipping.get("changes"),blocked.get("changes"));
                assertEquals(shipping.get("sources"),blocked.get("sources"));
                assertEquals(">=",received.get().at("/boundaryFacts/chg-shipping/baselineOperator").asText());
                assertEquals(4,count.get());

                shipping.put("idempotencyKey","shipping-overview");
                response.set("""
                        {"functionality":[{"n":1,"subject":"订单金额恰好为五千分时","ifTrue":"免运费","ifFalse":"收取运费"}],
                        "architecture":"未见模块边界变化。","impact":"门槛订单可能多付运费。",
                        "verification":"核对门槛金额及其相邻订单。"}
                        """);
                var overviewId=http.postJson(url,schema,shipping,CONSENT,202).path("jobId").asText();
                var detailed=finish(http,overviewId);
                assertEquals("AVAILABLE",detailed.path("suggestionStatus").asText());
                assertEquals("订单金额恰好为五千分时，基准版本免运费，当前版本收取运费。",
                        detailed.at("/suggestedChecks/0/overview/functionality/0").asText());
                assertEquals("未见模块边界变化。",detailed.at("/suggestedChecks/0/overview/architecture").asText());
                assertEquals(5,count.get());

                harness.restartWildFly(Map.of("devcheck.test.modelPort", properties.get("devcheck.test.modelPort"),
                        "devcheck.jobs.timeoutMs", "2000"));
                var history=http.get(path+"/change-reports?baselineCommitSha="+request.get("baselineCommitSha").asText()
                                +"&workingTreeSnapshotId="+request.get("workingTreeSnapshotId").asText(),
                        TEMPLATE+"/change-reports",200);
                assertTrue(history.findValues("reportId").contains(report.get("reportId")));
                assertEquals(2,history.size());
                assertEquals(report,finish(http,id));
                assertEquals(5,count.get());
                assertEquals(detailed,finish(http,overviewId));
                assertEquals(blocked,finish(http,shippingId));

                response.set(null);
                changed.put("idempotencyKey","provider-timeout");
                var slow=finish(http,http.postJson(url,schema,changed,CONSENT,202).path("jobId").asText());
                assertEquals("UNAVAILABLE",slow.path("suggestionStatus").asText());
                assertEquals("MODEL_TIMEOUT",slow.path("suggestionReason").asText());
                assertTrue(slow.path("suggestedChecks").isEmpty());
                assertEquals(request.get("impacts"),slow.get("impacts"));
                assertEquals(6,count.get());
                assertEquals(1,db.countRows("SELECT COUNT(*) FROM schema_migrations WHERE version = ?",
                        "V3__change_suggestions.sql"));
            }
        } finally { host.stop(0); }
    }
}
