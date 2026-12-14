package edu.devcheck.it;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.devcheck.contracts.ModelSession;
import edu.devcheck.it.support.PostgresInspector;
import com.sun.net.httpserver.HttpServer;
import edu.devcheck.it.env.DevCheckRuntimeHarness;
import edu.devcheck.it.support.ItHttpClient;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class DraftFlowIT {
    @Test void realStorageAndHttpModelDouble() throws Exception {
        var model = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var count = new AtomicInteger();
        var malformed = new java.util.concurrent.atomic.AtomicBoolean();
        var unauthorized = new java.util.concurrent.atomic.AtomicBoolean();
        var json = new ObjectMapper();
        model.createContext("/chat/completions", exchange -> {
            try (exchange) {
                count.incrementAndGet();
                var request = json.readTree(exchange.getRequestBody());
                var data = json.readTree(request.at("/messages/1/content").asText());
                if (data.path("sources").size()!=1 || !data.at("/sources/0/sourceId").asText().equals("source1")) {
                    exchange.sendResponseHeaders(400,-1);
                    return;
                }
                if (unauthorized.get()) {
                    byte[] error = "private-provider-message".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(401,error.length);
                    exchange.getResponseBody().write(error);
                    return;
                }
                var answer = Map.of("acId","AC1","snapshotId",data.path("snapshotId").asText(),
                        "relativeTestPath","src/test/java/PriceTest.java","sourceRefs",List.of("source1"),
                        "code",malformed.get() ? "class PriceTest { /* @Test */ }"
                                : "import org.junit.jupiter.api.Test; class PriceTest { @Test void price() {} }");
                byte[] bytes = json.writeValueAsBytes(Map.of("choices",List.of(Map.of("message",
                        Map.of("content",json.writeValueAsString(answer))))));
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        model.start();
        try (var harness = new DevCheckRuntimeHarness()) {
            harness.ensurePostgresReady();
            var settings = Map.of("devcheck.test.modelPort",String.valueOf(model.getAddress().getPort()));
            String secret=ModelSession.nonce();
            var session=new ModelSession(secret);
            harness.startWildFly(settings,Map.of(ModelSession.ENV,secret),true,false);
            try (var http = new ItHttpClient(harness.baseUrl())) {
                String tpl="/api/projects/{projectId}";
                String project=http.postJson("/api/projects","/api/projects",
                        Map.of("name","draft-"+UUID.randomUUID()),201).path("projectId").asText();
                String path="/api/projects/"+project;
                String file="src/main/java/Price.java";
                http.postJson(path+"/criteria",tpl+"/criteria",Map.of("acId","AC1","text","check price",
                        "expectedRevision",0,"selectedPaths",List.of(file)),201);
                String sid=http.postJson(path+"/snapshots",tpl+"/snapshots",Map.of(
                        "manifest",List.of(Map.of("path",file,"sha256","a".repeat(64)),
                                Map.of("path","Other.java","sha256","b".repeat(64))),
                        "chunks",List.of(Map.of("path",file,"sourceId","source1","startLine",1,"text","class Price {}"),
                                Map.of("path","Other.java","sourceId","source2","startLine",1,"text","class Other {}"))),
                        201).path("snapshotId").asText();
                var body=Map.of("snapshotId",sid,"acId","AC1","revision",1,"idempotencyKey","draft-"+UUID.randomUUID());
                var headers=Map.of("X-DevCheck-Model-Mode","backend","X-DevCheck-Model-Profile","deepseek-flash");
                String route=path+"/draft-jobs", schema=tpl+"/draft-jobs";
                assertEquals("NOT_IMPLEMENTED",http.postJson(route,schema,body,503).path("code").asText());
                assertEquals(0,count.get());
                String job=http.postJson(route,schema,body,headers,202).path("jobId").asText();
                var result=http.pollJobUntilTerminal(job, Duration.ofSeconds(35));
                assertEquals("SUCCEEDED",result.path("status").asText(),result.toString());
                assertEquals("REVIEW_REQUIRED",result.at("/draft/status").asText());
                assertEquals(sid,result.at("/draft/snapshotId").asText());
                assertEquals(job,http.postJson(route,schema,body,headers,202).path("jobId").asText());
                String challenge=ModelSession.nonce();
                var proof=http.sendRaw("GET","/api/health/model-proof?challenge="+challenge,null,Map.of());
                assertEquals(session.proof(challenge),json.readTree(proof.body()).get("proof").asText());
                var second = new HashMap<String,Object>(body);
                second.put("idempotencyKey","another-"+UUID.randomUUID());
                String payload=json.writeValueAsString(second);
                String marker="synthetic-"+UUID.randomUUID();
                var auth=Map.of("X-DevCheck-Model-Mode","session","X-DevCheck-Model-Profile","deepseek-flash",
                        "X-DevCheck-Model-Key",session.seal(project+"/draft-jobs:"+payload,marker));
                http.postJson(route,schema,body,auth,400);
                assertEquals(1,count.get());
                String id=http.postRaw(route,schema,payload,auth,202).path("jobId").asText();
                var sessionResult=http.pollJobUntilTerminal(id,Duration.ofSeconds(35));
                assertEquals("REVIEW_REQUIRED",sessionResult.at("/draft/status").asText());
                assertFalse(sessionResult.toString().contains(marker));
                var db=new PostgresInspector(harness);
                for (var table:List.of("analysis_jobs","test_drafts","audit_events")) {
                    assertEquals(0,db.countRows("SELECT COUNT(*) FROM "+table+" t WHERE row_to_json(t)::text LIKE ?",
                            "%"+marker+"%"));
                }
                assertFalse(java.nio.file.Files.readString(harness.serverLogPath()).contains(marker));
                malformed.set(true);
                var invalid = new HashMap<String,Object>(body);
                invalid.put("idempotencyKey","invalid-"+UUID.randomUUID());
                String invalidId = http.postJson(route,schema,invalid,headers,202).path("jobId").asText();
                var rejected = http.pollJobUntilTerminal(invalidId,Duration.ofSeconds(35));
                assertEquals("FAILED", rejected.path("status").asText());
                assertEquals("INVALID_DRAFT", rejected.at("/error/code").asText());
                assertFalse(rejected.hasNonNull("draft"));
                assertEquals(2,http.get(path+"/drafts",tpl+"/drafts",200).size());
                assertEquals(3,count.get());
                harness.restartWildFly(settings);
                http.postRaw(route,schema,payload,auth,400);
                assertEquals(job,http.postJson(route,schema,body,headers,202).path("jobId").asText());
                assertEquals(result.path("draft"),http.get(path+"/drafts",tpl+"/drafts",200).get(0));
                assertEquals(3,count.get());
                unauthorized.set(true);
                var denied = new HashMap<String,Object>(body);
                denied.put("idempotencyKey","denied-"+UUID.randomUUID());
                var deniedId = http.postJson(route,schema,denied,headers,202).path("jobId").asText();
                var failure = http.pollJobUntilTerminal(deniedId,Duration.ofSeconds(35));
                assertEquals("FAILED", failure.path("status").asText());
                assertEquals("MODEL_HTTP_401", failure.at("/error/code").asText());
                assertFalse(failure.toString().contains("private-provider-message"));
                assertEquals(2,http.get(path+"/drafts",tpl+"/drafts",200).size());
                assertEquals(4,count.get());
            }
        } finally { model.stop(0); }
    }
}
