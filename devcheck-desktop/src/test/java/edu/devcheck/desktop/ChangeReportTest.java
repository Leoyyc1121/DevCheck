package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import edu.devcheck.contracts.BackendTarget;
import edu.devcheck.local.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static edu.devcheck.desktop.Api.JSON;
import static org.junit.jupiter.api.Assertions.*;

class ChangeReportTest {
    private static ObjectNode sample() throws IOException {
        return (ObjectNode)JSON.readTree(Files.readString(Path.of("../fixtures/git/change-job-request.json")));
    }

    @Test void describesOnlyTheSupportedGuardAndSuggestsBoundaries() {
        String before="if (cost < 0) {";
        String more="if (cost < 0 || cost > 5000) {";
        assertTrue(ChangeNarrative.addedGuard(before,more,false).contains("cost 大于 5000"));
        assertTrue(ChangeNarrative.addedGuard(before,more,true).contains("4999、5000 和 5001"));
        assertNull(ChangeNarrative.addedGuard(before,"if (cost < 0 && tax > 5000) {",false));
        assertNull(ChangeNarrative.addedGuard(before,"if (cost <= 0 || cost > 5000) {",false));
    }

    @Test void actualGitDirectionSurvivesReverseEditAndStaleModelAdvice(@TempDir Path dir) throws Exception {
        var repo=GitFixtureBuilder.buildCleanBaselineRepo(dir).repoRoot();
        String path="src/main/java/demo/Shipping.java";
        var file=repo.resolve(path);
        var source="package demo;\nclass Shipping {\n    int fee(int total) {\n"
                +"        if (total >= 5000) {\n            return 0;\n        }\n        return 600;\n    }\n}\n";
        Files.writeString(file,source);
        assertEquals(0,new ProcessBuilder("git","add",path).directory(repo.toFile()).start().waitFor());
        assertEquals(0,new ProcessBuilder("git","-c","user.name=Demo","-c","user.email=test@example.invalid",
                "-c","commit.gpgSign=false","commit","-m","Shipping threshold")
                .directory(repo.toFile()).start().waitFor());
        Files.writeString(file,source.replace(">=",">"));
        var report=(ObjectNode)ChangeReport.request(new GitAnalyzer().compareToWorktree(repo,"main"),List.of());
        var fact=report.at("/changes/0");
        String direct=ChangeNarrative.describe(report,fact);
        assertTrue(direct.contains("基准「total >= 5000」，工作区「total > 5000」"),direct);
        assertTrue(direct.contains("由成立变为不成立"),direct);
        var info=JSON.createObjectNode();
        var ac=info.putArray("criteria").addObject().put("acId","AC-1").put("revision",1).put("text","满 5000 免运费");
        ac.putArray("selectedPaths").add(path);
        var review=ChangeNarrative.review(report,ac,new Api.State("p",info,null,null,null));
        assertTrue(review.contains("4999、5000 和 5001"),review);

        report.put("reportId","legacy").put("suggestionStatus","AVAILABLE");
        var check=report.putArray("suggestedChecks").addObject().put("text","Check the shipping fee.")
                .put("reason","The threshold comparison changed from exclusive to inclusive.");
        check.putArray("changeIds").add(fact.path("changeId").asText());
        check.putArray("possibleImpactIds");
        check.set("sourceRefs",fact.path("sourceRefs").deepCopy());
        ChangeReport.checkShape(report);
        assertFalse(ChangeReport.validSuggestions(report));
        assertTrue(ChangeReport.directionRejected(report));
        assertEquals(direct,ChangeNarrative.describe(report,fact));
        check.put("reason","Orders at the threshold may be charged incorrectly.");
        assertTrue(ChangeReport.validSuggestions(report));
        // Historical display uses only the saved sources, even after the actual file changes again.
        Files.writeString(file,source);
        assertEquals(direct,ChangeNarrative.describe(report,fact));
        for (var chunk:report.path("sources")) {
            if (path.equals(chunk.path("path").asText()))
                ((ObjectNode)chunk).put("side","BASELINE".equals(chunk.path("side").asText())?"WORKTREE":"BASELINE");
        }
        assertTrue(ChangeNarrative.describe(report,fact).contains("由不成立变为成立"));
    }

    @Test void allFactsSurviveCriterionFilteringAndVersionChecks() throws Exception {
        var report=sample();
        var all=Api.items(report.path("changes"));
        assertEquals(11,all.size());
        for(var fact:all) {
            String text=ChangeNarrative.describe(report,fact);
            assertTrue(text.contains(fact.path("path").asText()),text);
            if(fact.hasNonNull("oldPath")) assertTrue(text.contains(fact.path("oldPath").asText()),text);
            if(fact.path("path").asText().endsWith("/DiscountRule.java"))
                assertTrue(text.contains("MAX_PERCENT") && text.contains("「20」") && text.contains("「15」"),text);
        }
        var ac=JSON.createObjectNode().put("acId","AC-X").put("revision",3).put("text","检查优惠券");
        ac.putArray("selectedPaths").add("src/main/java/demo/legacy/LegacyCoupon.java")
                .add("src/main/java/demo/order/CouponCheckout.java");
        var info=JSON.createObjectNode();
        info.putArray("criteria").add(ac);
        var state=new Api.State("p",info,null,null,null);
        var ref=JSON.createObjectNode().put("acId","AC-X").put("revision",3);
        String review=ChangeNarrative.review(report,ref,state);
        assertTrue(review.contains("直接涉及") && review.contains("重命名") && review.contains("直接依赖"),review);
        ac.putArray("selectedPaths").add("other.java");
        assertTrue(ChangeNarrative.review(report,ref,state).contains("未发现关联"));
        assertTrue(ChangeNarrative.review(report,ref.put("revision",2),state).contains("无法核对"));
        assertEquals(11,report.path("changes").size());
    }

    @Test void targetPrecedenceAndUntrustedOrigins() {
        String other="http://localhost:18081/api/";
        var fallback=BackendTarget.resolve(null,null);
        assertEquals(BackendTarget.DEFAULT,fallback.origin().toString());
        assertFalse(fallback.external());
        assertTrue(BackendTarget.resolve(null,BackendTarget.DEFAULT).external());
        assertEquals("127.0.0.1:18081",new Api(BackendTarget.resolve("",other)).address());
        assertEquals("[::1]:18082",new Api(BackendTarget.resolve("http://[::1]:18082",other)).address());
        for (var invalid:List.of("http://127.0.0.1:18080","http://localhost:0","http://localhost:99999",
                "http://dev.example:8080","file:///demo","http://localhost:8080/?key=x","http://x@127.0.0.1:8080",
                "http://127.0.0.1:8080/api/projects","http://127.0.0.1:8080#fragment")) {
            assertThrows(IllegalArgumentException.class,()->BackendTarget.resolve(invalid,other));
        }
    }

    @Test void newComparisonCanRecoverFromAStoredDegradedResult(@TempDir Path dir) throws Exception {
        var repo=GitFixtureBuilder.buildMultiLayerRepo(dir);
        var set=new GitAnalyzer().compareToWorktree(repo.repoRoot(),"main");
        var first=ChangeReport.request(set,GitFixtureBuilder.DEFAULT_CRITERIA);
        var next=ChangeReport.request(set,GitFixtureBuilder.DEFAULT_CRITERIA);
        var rechecked=ChangeReport.request(set,GitFixtureBuilder.DEFAULT_CRITERIA,first.path("idempotencyKey").asText());
        assertEquals(first,rechecked);
        assertNotEquals(first,ChangeReport.request(set,List.of(),first.path("idempotencyKey").asText()));
        assertNotEquals(first.path("idempotencyKey"),next.path("idempotencyKey"),
                "A new comparison after degradation must not replay the previous job");
    }

    @Test void selectedCriteriaAndPinnedArchive(@TempDir Path dir) throws Exception {
        var built=GitFixtureBuilder.buildCleanBaselineRepo(dir);
        var disk=new Workspace(built.repoRoot());
        var set=new GitAnalyzer().compareToWorktree(disk,"main");
        var empty=ChangeReport.request(set,List.of());
        assertTrue(empty.path("criteria").isArray() && empty.path("criteria").isEmpty());
        assertFalse(set.hasAnalyzableNetChanges());
        var payload=ChangeReport.request(set,List.of(new DiffFacts.CriterionRef("AC2",2)));
        assertEquals(JSON.readTree("[{\"acId\":\"AC2\",\"revision\":2}]"),payload.path("criteria"));
        var data=JSON.readTree("""
                {"criteria":[{"acId":"AC1","revision":1},{"acId":"AC2","revision":2}]}
                """);
        var state=new Api.State("X",data,null,null,null);
        assertTrue(ChangeReport.criteriaCurrent(payload,state));
        assertTrue(ChangeReport.freshness(payload,state,disk).contains("一致"));
        ((ObjectNode)data.at("/criteria/1")).put("revision",3);
        assertFalse(ChangeReport.criteriaCurrent(payload,state));
        assertTrue(ChangeReport.freshness(payload,state,disk).contains("条件已变更"));
        Files.writeString(disk.root().resolve("src/main/java/demo/pricing/PriceService.java"),"// modified\n");
        assertTrue(ChangeReport.freshness(payload,state,disk).contains("工作区已变更"));
        assertEquals(built.baselineCommitSha(),payload.path("baselineCommitSha").asText());
    }

    @Test void rejectsSubstitutedReportsOrUnboundAdvice() throws Exception {
        ObjectNode request=sample(), result=request.deepCopy();
        result.remove("idempotencyKey");
        result.put("reportId","report-x").put("suggestionStatus","UNAVAILABLE");
        result.putArray("suggestedChecks");
        ChangeReport.checkShape(result);
        ChangeReport.checkBinding(request,result);
        for (String field:List.of("baselineCommitSha","workingTreeSnapshotId","sources","changes","impacts","criteria")) {
            var corrupt=result.deepCopy();
            corrupt.remove(field);
            assertThrows(IOException.class,()->ChangeReport.checkBinding(request,corrupt));
        }
        result.put("suggestionStatus","AVAILABLE");
        var check=result.withArray("suggestedChecks").addObject().put("text","review").put("reason","test");
        check.putArray("sourceRefs").add("unrelated-source");
        check.putArray("changeIds").add(request.at("/changes/0/changeId").asText());
        check.putArray("possibleImpactIds");
        assertThrows(IOException.class,()->ChangeReport.checkShape(result));
        check.putArray("sourceRefs").add(request.at("/sources/0/sourceId").asText());
        assertFalse(ChangeReport.validSuggestions(result)); // SKIPPED is not an active change
    }

    @Test void unrequestedAdviceDoesNotImplyAnEmptyDiff() throws Exception {
        var request=sample();
        var report=request.deepCopy().put("reportId","facts-only").put("suggestionStatus","NOT_REQUESTED");
        report.putArray("suggestedChecks");
        ChangeReport.checkBinding(request,report);
        assertEquals("保留改动事实 · 未请求模型建议",ChangeReport.notRequestedSummary(report));
        var empty=report.deepCopy();
        empty.putArray("changes");
        assertEquals("无净变化 · 未调用模型",ChangeReport.notRequestedSummary(empty));
        empty.withArray("changes").addObject().put("type","SKIPPED");
        assertEquals("无净变化 · 未调用模型",ChangeReport.notRequestedSummary(empty));
        report.withArray("suggestedChecks").addObject().put("text","untrusted");
        assertThrows(IOException.class,()->ChangeReport.checkBinding(request,report));
    }

    @Test void externalJobReceivesOnlyBackendConsentAndBoundFacts() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var posted=new AtomicInteger();
        var problems=new java.util.concurrent.ConcurrentLinkedQueue<String>();
        var request=sample();
        var report=request.deepCopy();
        report.remove("idempotencyKey");
        report.put("reportId","bound").put("suggestionStatus","UNAVAILABLE").putArray("suggestedChecks");
        server.createContext("/api/",exchange->{
            try (exchange) {
                boolean post=exchange.getRequestMethod().equals("POST");
                var headers=exchange.getRequestHeaders();
                if (headers.containsKey("X-DevCheck-Model-Key") || headers.containsKey("X-DevCheck-Fixture"))
                    problems.add("unexpected header");
                var body=JSON.createObjectNode().put("jobId","j").put("kind","CHANGE");
                if (post) {
                    posted.incrementAndGet();
                    if (!"backend".equals(headers.getFirst("X-DevCheck-Model-Mode"))
                            || !exchange.getRequestURI().getPath().equals("/api/projects/p/change-jobs")
                            || !request.equals(JSON.readTree(exchange.getRequestBody()))) problems.add("invalid payload");
                    body.put("status","QUEUED");
                } else {
                    if (headers.containsKey("X-DevCheck-Model-Mode") || !exchange.getRequestURI().getPath().equals("/api/jobs/j"))
                        problems.add("invalid poll");
                    body.put("status","SUCCEEDED").set("changeReport",report);
                }
                var bytes=JSON.writeValueAsBytes(body);
                exchange.getResponseHeaders().set("X-DevCheck-Mode","REAL");
                exchange.sendResponseHeaders(post?202:200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            String explicit="http://127.0.0.1:"+server.getAddress().getPort();
            var api=new Api(BackendTarget.resolve(explicit,null));
            var key=new Api.Consent("synthetic",()->true);
            for (var url:List.of(explicit,BackendTarget.DEFAULT)) {
                var peer=new Api(BackendTarget.resolve(url,null));
                assertThrows(IOException.class,()->peer.analyzeChanges("/projects/p",request,key,"",()->false));
            }
            assertThrows(IOException.class,()->api.analyzeChanges("/projects/p",request,null,"",()->false));
            assertThrows(IOException.class,()->new Api(18080,true).analyzeChanges("/projects/p",request,null,"",()->false));
            var revoked=new Api.Consent(null,()->false);
            assertThrows(IOException.class,()->api.analyzeChanges("/projects/p",request,revoked,"",()->false));
            var backend=new Api.Consent(null,()->true);
            assertEquals(report,api.analyzeChanges("/projects/p",request,backend,"gitSuccess",()->false));
            assertEquals(1,posted.get());
            assertTrue(problems.isEmpty(),problems.toString());
        } finally { server.stop(0); }
    }

    @Test void malformedHistoryEntryDoesNotHideOtherReports() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var valid=sample();
        valid.remove("idempotencyKey");
        valid.put("reportId","retained").put("suggestionStatus","UNAVAILABLE").putArray("suggestedChecks");
        var damaged=valid.deepCopy();
        damaged.put("reportId","damaged");
        ((ObjectNode)damaged.at("/impacts/0")).putArray("sourceRefs").add("unknown");
        server.createContext("/api/projects/p/change-reports",e->{
            try(e) {
                byte[] bytes=JSON.writeValueAsBytes(List.of(damaged,valid));
                e.getResponseHeaders().set("X-DevCheck-Mode","REAL");
                e.sendResponseHeaders(200,bytes.length);
                e.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var history=new Api(server.getAddress().getPort(),false).changeHistory("/projects/p","");
            assertEquals(1,history.rejected());
            assertEquals(List.of(valid),history.reports());
            var invalid=ChangeReport.history(JSON.createArrayNode().add(damaged));
            assertEquals(1,invalid.rejected());
            assertTrue(invalid.reports().isEmpty());
        } finally { server.stop(0); }
    }
}
