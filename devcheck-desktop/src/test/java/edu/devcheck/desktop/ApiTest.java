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
}
