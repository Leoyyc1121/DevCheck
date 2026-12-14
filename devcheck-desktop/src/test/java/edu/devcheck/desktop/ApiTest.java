package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import edu.devcheck.local.Workspace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
import static edu.devcheck.desktop.Api.JSON;

class ApiTest {
    @Test void uploadTimeoutLooksUpOnlyTheCommittedRunWithoutReauthorizing() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var posts = new java.util.concurrent.atomic.AtomicInteger();
        var gets = new java.util.concurrent.atomic.AtomicInteger();
        var leaked = new java.util.concurrent.atomic.AtomicBoolean();
        var run = new edu.devcheck.local.MavenRunner.Run("run-42","s","a","a","a","b","b",true,0,
                "FINISHED",java.util.List.of(),java.util.List.of(),null,null);
        String base="/projects/p";
        server.createContext("/api"+base+"/runs", e -> {
            try(e) {
                e.getRequestBody().readAllBytes();
                posts.incrementAndGet();
                try { Thread.sleep(750); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
        });
        server.createContext("/api"+base+"/acceptance-reports", e -> {
            try(e) {
                if (!"GET".equals(e.getRequestMethod()) || !"runId=run-42".equals(e.getRequestURI().getQuery())
                        || e.getRequestHeaders().keySet().stream().anyMatch(k -> k.toLowerCase(java.util.Locale.ROOT)
                                .startsWith("x-devcheck-model-"))) leaked.set(true);
                String id = gets.incrementAndGet()==1 ? "run-42" : "other";
                byte[] data = JSON.writeValueAsBytes(java.util.List.of(java.util.Map.of("runId",id,"snapshotId","s")));
                e.getResponseHeaders().set("X-DevCheck-Mode","REAL");
                e.sendResponseHeaders(200,data.length);
                e.getResponseBody().write(data);
            }
        });
        server.start();
        try {
            var api = new Api(server.getAddress().getPort(),false,java.time.Duration.ofMillis(450));
            var consent = new Api.Consent(null,()->true);
            assertEquals("run-42",api.submitRun(base,run,consent).at("/0/runId").asText());
            assertThrows(IOException.class,()->api.submitRun(base,run,consent));
            assertEquals(2,posts.get());
            assertEquals(2,gets.get());
            assertFalse(leaked.get());
        } finally { server.stop(0); }
    }
    @Test void historyRequiresEveryBinding(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("pom.xml"),"<project><artifactId>sample</artifactId></project>");
        Workspace ws=new Workspace(dir);
        var state=JSON.readTree("""
                {"criteria":[{"acId":"AC","revision":2}],"latestSnapshotId":"s"}
                """);
        var mappings=JSON.readTree("""
                [{"acId":"AC","revision":2,"mappingVersion":2,"requiredTestcaseKeys":["demo.PriceTest#rejectsNegative"]}]
                """);
        var manifest=JSON.createObjectNode().put("snapshotId","s");
        manifest.putArray("manifest").addObject().put("path","pom.xml")
                .put("sha256",ws.snapshot(Workspace.Scope.SOURCE).files().get("pom.xml"));
        var saved=new Api.State("p",state,mappings,JSON.createArrayNode(),manifest);
        ObjectNode report=JSON.createObjectNode().put("acId","AC").put("revision",2).put("snapshotId","s")
                .put("mappingVersion",2).put("testSuiteHash",ws.snapshot(Workspace.Scope.TEST).hash());
        assertTrue(saved.reportCurrent(report,ws));
        assertFalse(saved.reportCurrent(report.deepCopy().put("mappingVersion",1),ws));
        assertFalse(saved.reportCurrent(report.deepCopy().put("revision",1),ws));
        assertFalse(saved.reportCurrent(report.deepCopy().put("snapshotId","old"),ws));
        for (String field : new String[]{"testSuiteHash","mappingVersion","snapshotId","revision"}) {
            var copy=report.deepCopy();
            copy.remove(field);
            assertFalse(saved.reportCurrent(copy,ws));
        }
        Files.createDirectories(dir.resolve("src/test/java"));
        Path test=dir.resolve("src/test/java/NewTest.java");
        Files.writeString(test,"class NewTest {}");
        assertFalse(saved.reportCurrent(report,ws));
        Files.delete(test);
        Files.writeString(dir.resolve("pom.xml"),"<!-- change -->",StandardOpenOption.APPEND);
        assertFalse(saved.reportCurrent(report,ws));
    }
    @Test void draftErrorsShowOnlyValidatedStatusAndLocalAdvice() {
        assertTrue(Api.draftFailure("MODEL_HTTP_401").contains("401 · 认证未通过"));
        assertTrue(Api.draftFailure("MODEL_HTTP_429").contains("调用频率"));
        assertTrue(Api.draftFailure("INVALID_DRAFT").contains("未写入"));
        assertEquals("草稿作业失败，请检查服务", Api.draftFailure("MODEL_HTTP_401 private-demo"));
    }

    @Test void neverAttachModelConsentToOtherRequests() {
        var client = new Api(18080,false);
        var consent = new Api.Consent("synthetic-marker",()->true);
        var body = java.util.Map.of("revision",1);
        String path = "/projects/p/draft-jobs";
        assertThrows(IOException.class,()->client.request(path,body,"",consent));
        assertThrows(IOException.class,()->new Api(18080,true).request(path,body,"",consent));
        assertThrows(IOException.class,()->client.request("/projects",body,"",consent));
        assertThrows(IOException.class,()->client.request(path,body,"",new Api.Consent(null,()->false)));
    }

    @Test void noFixtureOrPrivateErrorsInRealMode() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/fake",e->{
            e.getResponseHeaders().set("X-DevCheck-Mode","FIXTURE");
            e.sendResponseHeaders(200,-1);
            e.close();
        });
        server.createContext("/api/error",e->{
            byte[] body="{\"code\":\"INVALID_INPUT\",\"message\":\"Authorization: private-demo\"}".getBytes();
            e.getResponseHeaders().set("X-DevCheck-Mode","REAL");
            e.sendResponseHeaders(400,body.length);
            e.getResponseBody().write(body);
            e.close();
        });
        server.start();
        try {
            var api=new Api(server.getAddress().getPort(),false);
            assertThrows(IOException.class,()->api.get("/fake"));
            var error=assertThrows(IOException.class,()->api.get("/error"));
            assertFalse(error.getMessage().contains("private-demo"));
            assertTrue(error.getMessage().contains("INVALID_INPUT"));
        } finally { server.stop(0); }
    }

    @Test void requireOneRealModeOnEverySuccessfulResponse() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/",e->{
            try(e) {
                if (e.getRequestURI().getPath().endsWith("/ambiguous")) {
                    e.getResponseHeaders().add("X-DevCheck-Mode","REAL");
                    e.getResponseHeaders().add("X-DevCheck-Mode","FIXTURE");
                }
                e.sendResponseHeaders(200,2);
                e.getResponseBody().write("[]".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        });
        server.start();
        try {
            var api=new Api(server.getAddress().getPort(),false);
            for (var path:java.util.List.of("/projects","/jobs/j","/projects/p/change-reports","/ambiguous")) {
                var error=assertThrows(IOException.class,()->api.get(path),path);
                assertTrue(error.getMessage().contains("模式"),error.getMessage());
            }
        } finally { server.stop(0); }
    }
}
