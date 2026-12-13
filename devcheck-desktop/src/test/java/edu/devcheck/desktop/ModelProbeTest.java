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
    @Test void onlyReturnsControlledStatusText() {
        var sample = "{\"choices\":[{\"message\":{\"content\":\"fake-private-data\"}}]}".getBytes(StandardCharsets.UTF_8);
        assertEquals(ModelProbe.OK,ModelProbe.result(200,sample));
        assertNotEquals(ModelProbe.OK,ModelProbe.result(200,"{}".getBytes(StandardCharsets.UTF_8)));
        for (int code : new int[]{200,302,400,401,403,429,500})
            assertFalse(ModelProbe.result(code,sample).contains("fake-private-data"));
    }
}
