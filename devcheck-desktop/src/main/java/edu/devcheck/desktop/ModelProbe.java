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
        var payload = Map.of("model", model, "max_tokens", 16, "stream", false,
                "messages", List.of(Map.of("role","user","content","回复 OK")));
        return authorized(base,key,"/chat/completions").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload))).build();
    }

    static HttpRequest catalog(String base,String key) {
        return authorized(base,key,"/models").GET().build();
    }

    private static HttpRequest.Builder authorized(String base,String key,String path) {
        if (!key.matches("[!-~]{8,2048}") || key.contains("*"))
            throw new IllegalArgumentException("请粘贴完整的有效密钥，不要复制带星号的摘要");
        URI endpoint;
        try {
            endpoint = URI.create(base.strip().replaceFirst("/+$", "") + path);
            if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost()==null
                    || endpoint.getRawUserInfo()!=null || endpoint.getRawQuery()!=null
                    || endpoint.getRawFragment()!=null || endpoint.getPort()>65535)
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException bad) {
            throw new IllegalArgumentException("请填写受信任的 HTTPS 接口地址，不含账号、参数或片段");
        }
        return HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(30))
                .header("Accept","application/json")
                .header("User-Agent","DevCheck/0.1")
                .header("Authorization","Bearer "+key);
    }

    static String catalogResult(int status,byte[] body,String model) {
        if (status==404 || status==405) return "HTTP "+status+" · 该网关未提供模型列表，请查看服务使用说明";
        if (status!=200) return result(status,body);
        try {
            var root = JSON.readTree(body);
            var models = root==null ? null : root.path("data");
            if (models!=null && models.isArray()) {
                boolean caseMismatch=false;
                for (var item:models) {
                    var id=item.path("id");
                    if (!id.isTextual() || id.asText().isBlank()) continue;
                    if (id.asText().equals(model)) return "HTTP 200 · 列表包含当前模型。尚未验证生成权限";
                    if (id.asText().equalsIgnoreCase(model)) caseMismatch=true;
                }
                if (caseMismatch) return "HTTP 200 · 模型 ID 大小写不符，请从模型卡片复制";
                if (model.isBlank()) return "HTTP 200 · 已读取模型列表，请填写模型 ID 后比对";
                return "HTTP 200 · 返回的列表未包含当前模型，请核对 ID 和套餐授权";
            }
        } catch (IOException ignored) { /* no gateway text in the UI */ }
        return "HTTP 200 · 模型列表格式无法识别，请检查服务使用说明";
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
            if (why.contains("密钥不能为空") || why.contains("未提供密钥") || why.contains("missing api key")
                    || why.contains("missing authorization") || why.contains("未提供令牌"))
                return "服务提示未收到密钥，请核对网关的认证方式和转发设置";
            if (why.contains("expired") || why.contains("过期"))
                return "服务提示已过期，请核对当前套餐和密钥有效期";
            if (why.contains("quota") || why.contains("余额") || why.contains("额度") || why.contains("积分"))
                return "服务提示额度问题，请检查套餐余额和密钥子限额";
            if (why.matches("(?s).*\\bip\\b.*") || why.contains("ip地址") || why.contains("白名单") || why.contains("校园网"))
                return "服务提示网络访问限制，请核对校园网要求和密钥的 IP 设置";
            if (why.contains("密钥") || why.contains("api key") || why.contains("apikey") || why.contains("api_key")
                    || why.contains("令牌") || why.contains("invalid token")) {
                if (why.contains("无效") || why.contains("错误") || why.contains("不存在")
                        || why.contains("不正确") || why.contains("invalid") || why.contains("not found"))
                    return "服务提示密钥无效，请从已启用的密钥条目复制完整值";
                if (why.contains("禁用") || why.contains("停用") || why.contains("disabled"))
                    return "服务提示密钥已停用，请在平台核对密钥状态";
            }
            if (why.contains("model") || why.contains("模型"))
                return "服务提示模型访问受限，请核对模型 ID 和套餐授权范围";
            if (why.contains("套餐") || why.contains("订阅") || why.contains("subscription"))
                return "服务提示套餐问题，请核对套餐有效期和可用范围";
            if (why.contains("用户") || why.contains("账号") || why.contains("账户") || why.contains("account"))
                return "服务提示账号受限，请检查校内账号的 API 使用权限";
            if (why.contains("密钥") || why.contains("api key") || why.contains("令牌"))
                return "服务提示密钥相关问题，请核对密钥与授权范围";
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

    static String run(HttpRequest request, String model) {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                if (request.method().equals("GET"))
                    return catalogResult(response.statusCode(),body.readNBytes(524288),model);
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
