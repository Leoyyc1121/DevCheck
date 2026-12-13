package edu.devcheck.desktop;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.io.IOException;
import static edu.devcheck.desktop.Api.JSON;

/** One explicit connectivity check. No project, draft or report data can be supplied. */
final class ModelProbe {
    static final String BASE = "https://agi.tongji.edu.cn/v1";
    static final String DEFAULT_MODEL = "DeepSeek-V4.1-Flash";
    static final String OK = "连接成功 · HTTP 200 · 已收到模型响应";
    private ModelProbe() {}

    static HttpRequest request(String base, String model, String key) throws IOException {
        if (model.isBlank() || !model.matches("[\\p{L}\\p{N}._:/@+-]{1,160}") || model.startsWith("sk-"))
            throw new IllegalArgumentException("请填写模型 ID，不要在此处输入密钥");
        if (!key.matches("[!-~]{8,2048}") || key.contains("*"))
            throw new IllegalArgumentException("请粘贴完整的有效密钥，不要复制带星号的摘要");
        URI endpoint;
        try {
            endpoint = URI.create(base.strip().replaceFirst("/+$", "") + "/chat/completions");
            if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost()==null
                    || endpoint.getRawUserInfo()!=null || endpoint.getRawQuery()!=null
                    || endpoint.getRawFragment()!=null || endpoint.getPort()>65535)
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException bad) {
            throw new IllegalArgumentException("请填写受信任的 HTTPS 接口地址，不含账号、参数或片段");
        }
        var payload = Map.of("model", model, "max_tokens", 16, "stream", false,
                "messages", List.of(Map.of("role","user","content","回复 OK")));
        return HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(30))
                .header("Content-Type","application/json")
                .header("Authorization","Bearer "+key)
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload))).build();
    }

    static String result(int status, byte[] body) {
        if (status==200) {
            try {
                var reply = JSON.readTree(body);
                if (reply!=null && reply.at("/choices/0/message").isObject()
                        && (reply.at("/choices/0/message/content").isTextual()
                        || reply.at("/choices/0/message/reasoning_content").isTextual())) return OK;
            } catch (IOException ignored) { /* never show a provider response body */ }
            return "响应格式不匹配，请检查模型是否支持 Chat Completions";
        }
        return "HTTP "+status+" · "+switch(status) {
            case 401,403 -> "密钥已过期或没有模型权限";
            case 400,404,422 -> "请核对 API 地址、模型 ID 和接口兼容性";
            case 402,429 -> "请检查模型额度和调用频率";
            default -> "请求未成功，请核对服务状态";
        };
    }

    static String run(HttpRequest request) {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                return result(response.statusCode(), body.readNBytes(65536));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "已取消连接测试";
        } catch (IOException | RuntimeException ignored) {
            return "连接未成功，请检查网络、证书和服务地址";
        }
    }
}
