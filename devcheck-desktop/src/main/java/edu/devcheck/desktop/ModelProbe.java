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
                .header("Content-Type","application/json").header("Accept","application/json")
                .header("User-Agent","DevCheck/0.1")
                .header("Authorization","Bearer "+key)
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload))).build();
    }

    // Never echo a server message, URL, input key or HTML. Only local, fixed hints are returned.
    private static String forbidden(byte[] body) {
        String fallback = "服务拒绝访问，原因未明确。请核对新密钥、模型授权与校内网络要求";
        try {
            var data = JSON.readTree(body);
            if (data==null || !data.isObject()) return fallback;
            String why = (data.path("error").asText("")+" "+data.at("/error/code").asText("")+" "
                    +data.at("/error/type").asText("")+" "+data.at("/error/message").asText("")+" "
                    +data.path("message").asText("")+" "+data.path("code").asText(""))
                    .toLowerCase(java.util.Locale.ROOT);
            if (why.contains("expired") || why.contains("过期"))
                return "服务提示已过期，请核对当前套餐和密钥有效期";
            if (why.contains("quota") || why.contains("余额") || why.contains("额度") || why.contains("积分"))
                return "服务提示额度问题，请检查套餐余额和密钥子限额";
            if (why.matches("(?s).*\\bip\\b.*") || why.contains("ip地址") || why.contains("白名单") || why.contains("校园网"))
                return "服务提示网络访问限制，请核对校园网要求和密钥的 IP 设置";
            if (why.contains("model") || why.contains("模型"))
                return "服务提示模型访问受限，请核对模型 ID 和套餐授权范围";
            if (why.contains("invalid_api_key") || why.contains("invalid token") || why.contains("无效的令牌"))
                return "服务提示密钥无效，请使用新启用的 Key";
        } catch (IOException malformed) {
            String start = new String(body,0,Math.min(256,body.length),java.nio.charset.StandardCharsets.UTF_8)
                    .stripLeading().toLowerCase(java.util.Locale.ROOT);
            if (start.startsWith("<html") || start.startsWith("<!doctype html"))
                return "收到网页而非 API 响应，请核对网关地址和校园网访问要求";
        }
        return fallback;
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
            case 401 -> "认证未通过，请从平台重新复制有效密钥";
            case 403 -> forbidden(body);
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
