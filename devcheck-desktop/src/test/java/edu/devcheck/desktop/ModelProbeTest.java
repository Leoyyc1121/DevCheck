package edu.devcheck.desktop;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModelProbeTest {
    @Test void sendsOnlyToSelectedHttpsEndpoint() throws Exception {
        var request = ModelProbe.request(ModelProbe.BASE+"/",ModelProbe.DEFAULT_MODEL,"test-fixture");
        assertEquals("https://agi.tongji.edu.cn/v1/chat/completions",request.uri().toString());
        assertEquals("POST",request.method());
        assertEquals("Bearer test-fixture",request.headers().firstValue("Authorization").orElseThrow());
        assertFalse(request.toString().contains("test-fixture"));
        assertEquals(30,request.timeout().orElseThrow().toSeconds());
    }
    @Test void refusesBadInputWithoutSending() {
        for (var base : new String[]{"http://example.org","https://u@example.org","https://example.org?x=1","https://example.org/#fragment"})
            assertThrows(IllegalArgumentException.class,()->ModelProbe.request(base,"m","test-fixture"));
        assertThrows(IllegalArgumentException.class,()->ModelProbe.request(ModelProbe.BASE,"","test-fixture"));
        assertThrows(IllegalArgumentException.class,()->ModelProbe.request(ModelProbe.BASE,"m","masked*****"));
    }
    @Test void forbiddenUsesFixedHintsAndNeverEchoesErrors() {
        for (var row : new String[][]{{"model denied","模型访问"},{"token expired","过期"},{"IP not allowed","网络访问"},
                {"insufficient_quota","额度"},{"invalid_api_key","密钥无效"},{"forbidden","原因未明确"}}) {
            String response="{\"error\":{\"message\":\""+row[0]+" private-value\"}}";
            String hint=ModelProbe.result(403,response.getBytes(StandardCharsets.UTF_8));
            assertTrue(hint.contains(row[1]),hint);
            assertFalse(hint.contains("private-value"));
        }
        assertTrue(ModelProbe.result(403,"<html>gateway</html>".getBytes(StandardCharsets.UTF_8)).contains("网页"));
    }
    @Test void catalogIsReadOnlyAndComparesIdsLocally() {
        var request=ModelProbe.catalog(ModelProbe.BASE+"/","fake-session");
        assertEquals(ModelProbe.BASE+"/models",request.uri().toString());
        assertEquals("GET",request.method());
        assertTrue(request.bodyPublisher().isEmpty());
        assertEquals("Bearer fake-session",request.headers().firstValue("Authorization").orElseThrow());
        var body="{\"data\":[{\"id\":\"Test-1\"}]}".getBytes(StandardCharsets.UTF_8);
        assertTrue(ModelProbe.catalogResult(200,body,"Test-1").contains("列表包含当前模型"));
        assertTrue(ModelProbe.catalogResult(200,body,"test-1").contains("大小写"));
        assertTrue(ModelProbe.catalogResult(200,body,"other").contains("未包含"));
        assertFalse(ModelProbe.catalogResult(200,body,"other").contains("Test-1"));
        assertTrue(ModelProbe.catalogResult(405,body,"other").contains("未提供模型列表"));
        assertThrows(IllegalArgumentException.class,()->ModelProbe.catalog("http://localhost","fake-session"));
        assertThrows(IllegalArgumentException.class,()->ModelProbe.catalog(ModelProbe.BASE,""));
    }

    @Test void classifiesCampusErrorsWithoutShowingTheOriginal() {
        for (var row : new String[][]{{"API密钥不能为空","未收到密钥"},{"API密钥不正确","密钥无效"},
                {"API密钥不存在","密钥无效"},{"API密钥已禁用","已停用"},{"套餐不可用","套餐问题"}}) {
            byte[] b=("{\"error\":{\"code\":403,\"message\":\""+row[0]+" sensitive\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            var hint=ModelProbe.catalogResult(403,b,"test");
            assertTrue(hint.contains(row[1]),hint);
            assertFalse(hint.contains("sensitive"));
        }
    }

    @Test void httpClientDeliversBearerButDoesNotFollowRedirects() throws Exception {
        var local = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var observed=new java.util.concurrent.ConcurrentLinkedQueue<String>();
        local.createContext("/", exchange -> {
            try (exchange) {
                observed.add(exchange.getRequestMethod()+" "+exchange.getRequestURI().getPath()+" "
                        +exchange.getRequestHeaders().getFirst("Authorization"));
                if(exchange.getRequestURI().getPath().endsWith("/models")) {
                    exchange.getResponseHeaders().set("Location","/unexpected");
                    exchange.sendResponseHeaders(302,-1);
                } else {
                    byte[] sample="{\"choices\":[{\"message\":{\"content\":\"OK\"}}]}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200,sample.length);
                    exchange.getResponseBody().write(sample);
                }
            }
        });
        local.start();
        try {
            for (var req : new java.net.http.HttpRequest[]{
                    ModelProbe.catalog("https://example.org/v1","fake-session"),
                    ModelProbe.request("https://example.org/v1","sample","fake-session")}) {
                var localUri=java.net.URI.create("http://127.0.0.1:"+local.getAddress().getPort()+req.uri().getPath());
                var copy=java.net.http.HttpRequest.newBuilder(req,(name,value)->true).uri(localUri).build();
                String status=ModelProbe.run(copy,"sample");
                if(copy.method().equals("GET")) assertTrue(status.contains("302"));
                else assertEquals(ModelProbe.OK,status);
            }
            assertEquals(java.util.List.of("GET /v1/models Bearer fake-session","POST /v1/chat/completions Bearer fake-session"),
                    java.util.List.copyOf(observed));
        } finally { local.stop(0); }
    }

    @Test void onlyReturnsControlledStatusText() {
        var sample = "{\"choices\":[{\"message\":{\"content\":\"fake-private-data\"}}]}".getBytes(StandardCharsets.UTF_8);
        assertEquals(ModelProbe.OK,ModelProbe.result(200,sample));
        assertNotEquals(ModelProbe.OK,ModelProbe.result(200,"{}".getBytes(StandardCharsets.UTF_8)));
        for (int code : new int[]{200,302,400,401,403,429,500})
            assertFalse(ModelProbe.result(code,sample).contains("fake-private-data"));
    }
}
