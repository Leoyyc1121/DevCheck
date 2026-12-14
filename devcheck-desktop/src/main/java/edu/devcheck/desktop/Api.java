package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.*;
import edu.devcheck.local.*;
import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.contracts.ModelSession;
import edu.devcheck.contracts.BackendTarget;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.stream.StreamSupport;

/** Wire adapter. The client never depends on persistence classes or executes model-supplied instructions. */
final class Api {
    static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final String endpoint;
    private final Duration uploadTimeout;
    final boolean fixture;
    final boolean external;

    Api(BackendTarget target) {
        this.endpoint = target.origin() + "/api";
        this.uploadTimeout = Duration.ofSeconds(45);
        this.fixture = false;
        this.external = target.external();
    }

    String address() { return URI.create(endpoint).getRawAuthority(); }

    Api(int port, boolean fixture) {
        this(port, fixture, Duration.ofSeconds(45));
    }
    Api(int port, boolean fixture, Duration uploadTimeout) {
        this.uploadTimeout = uploadTimeout;
        this.endpoint = "http://127.0.0.1:" + port + "/api";
        this.fixture = fixture;
        this.external = true;
    }
    static String id(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+","%20");
    }
    static List<JsonNode> items(JsonNode array) {
        return StreamSupport.stream(array.spliterator(),false).toList();
    }
    JsonNode request(String path, Object body, String scenario) throws IOException, InterruptedException {
        return request(path,body,scenario,null);
    }
    static final class Consent {
        private final String key;
        private final BooleanSupplier valid;
        Consent(String key, BooleanSupplier valid) { this.key=key; this.valid=valid; }
    }
    JsonNode request(String path,Object body,String scenario,Consent consent) throws IOException, InterruptedException {
        Duration timeout = body!=null && path.endsWith("/runs") ? uploadTimeout : Duration.ofSeconds(45);
        var builder = HttpRequest.newBuilder(URI.create(endpoint + path)).timeout(timeout)
                .header("Accept","application/json");
        if (body != null) {
            String payload = JSON.writeValueAsString(body);
            Workspace.checkPublicText(payload);
            if (consent!=null) {
                if (fixture || !path.matches("/projects/[^/]+/(draft-jobs|runs|change-jobs)"))
                    throw new IOException("此请求不允许模型授权");
                builder.header("X-DevCheck-Model-Profile","deepseek-flash");
                if (consent.key==null) {
                    builder.header("X-DevCheck-Model-Mode","backend");
                } else {
                    String secret=System.getenv(ModelSession.ENV);
                    if (external || secret==null || !endpoint.equals("http://127.0.0.1:8080/api"))
                        throw new IOException("会话模式需要一键启动的本机后端");
                    String challenge=ModelSession.nonce();
                    String proof=request("/health/model-proof?challenge="+challenge,null,"").path("proof").asText();
                    try {
                        var session=new ModelSession(secret);
                        if (!session.proof(challenge).equals(proof)) throw new java.security.GeneralSecurityException();
                        String binding=URLDecoder.decode(path.substring("/projects/".length()),StandardCharsets.UTF_8)+":"+payload;
                        builder.header("X-DevCheck-Model-Mode","session")
                                .header("X-DevCheck-Model-Key",session.seal(binding,consent.key));
                    } catch (Exception mismatch) {
                        throw new IOException("本机后端身份验证失败");
                    }
                }
                if (!consent.valid.getAsBoolean()) throw new IOException("模型授权已取消");
            }
            builder.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(payload));
        }
        if (fixture && !scenario.isBlank()) builder.header("X-DevCheck-Fixture",scenario);
        var response = HTTP.send(builder.build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        var marker = response.headers().firstValue("X-DevCheck-Mode")
                .orElse(path.equals("/health/ready") || fixture ? "" : "REAL");
        if (!marker.equals(fixture ? "FIXTURE" : "REAL")) throw new IOException("服务模式不匹配，请重新连接");
        JsonNode data;
        try { data = JSON.readTree(response.body()); }
        catch (IOException e) { throw new IOException("服务响应格式错误"); }
        if (data == null || data.isMissingNode()) throw new IOException("服务未返回数据");
        if (response.statusCode()/100 != 2) {
            String code = data.path("code").asText("");
            if (!code.matches("[A-Z_]{2,40}")) code = "HTTP_ERROR";
            throw new IOException(code + " · HTTP " + response.statusCode() + switch (code) {
                case "NOT_IMPLEMENTED" -> " · 当前后端未接入此处理器";
                case "QUEUE_FULL" -> " · 服务繁忙，请稍后重试";
                case "INVALID_INPUT" -> " · 请核对输入、所选服务及模型授权";
                case "SNAPSHOT_CONFLICT" -> " · 版本冲突，请刷新后重新确认";
                default -> " · 请求未完成";
            });
        }
        return data;
    }
    JsonNode get(String path) throws Exception { return request(path,null,""); }
    JsonNode post(String path,Object body) throws Exception { return request(path,body,""); }
    JsonNode projects() throws Exception {
        var health = get("/health/ready");
        if (!health.path("status").asText().equals("UP")
                || !health.path("mode").asText().equals(fixture?"FIXTURE":"REAL"))
            throw new IOException("服务尚未就绪或模式不符");
        var list=get("/projects");
        if (!list.isArray()) throw new IOException("项目列表格式错误");
        return list;
    }
    static String path(String project) { return "/projects/" + id(project); }

    record State(String project, JsonNode info, JsonNode mappings, JsonNode drafts, JsonNode snapshot) {
        String base() { return path(project); }
        String sid() { return info.path("latestSnapshotId").asText(""); }
        JsonNode ac(String ac) {
            return items(info.path("criteria")).stream().filter(c -> c.path("acId").asText().equals(ac))
                    .findFirst().orElse(JSON.nullNode());
        }
        JsonNode mapping(String ac) {
            return items(mappings).stream().filter(m -> m.path("acId").asText().equals(ac)
                    && m.path("revision").asInt() == ac(ac).path("revision").asInt()).findFirst().orElse(JSON.nullNode());
        }
        Review.Ref ref(String ac) {
            return new Review.Ref(ac,ac(ac).path("revision").asInt(),mapping(ac).path("mappingVersion").asInt());
        }
        String hash() {
            Map<String,String> files = new TreeMap<>();
            for (var entry : snapshot.path("manifest")) files.put(entry.path("path").asText(),entry.path("sha256").asText());
            return ContentHashes.manifest(files);
        }
        Review.Context context() throws IOException {
            if (sid().isBlank() || !sid().equals(snapshot.path("snapshotId").asText()))
                throw new IOException("请先上传快照");
            return new Review.Context(project,sid(),hash(),items(info.path("criteria")).stream()
                    .map(c -> ref(c.path("acId").asText())).sorted(Comparator.comparing(Review.Ref::acId)).toList());
        }
        boolean current(JsonNode item) {
            var ref = ref(item.path("acId").asText());
            return ref.revision()>0 && ref.revision()==item.path("revision").asInt()
                    && sid().equals(item.path("snapshotId").asText());
        }
        boolean reportCurrent(JsonNode item, Workspace local) throws IOException {
            return current(item) && ref(item.path("acId").asText()).mappingVersion()==item.path("mappingVersion").asInt(-1)
                    && local.snapshot(Workspace.Scope.SOURCE).hash().equals(hash())
                    && local.snapshot(Workspace.Scope.TEST).hash().equals(item.path("testSuiteHash").asText());
        }
        Review.Draft checkedDraft(JsonNode draft) throws IOException {
            if (!current(draft) || !"REVIEW_REQUIRED".equals(draft.path("status").asText()))
                throw new IOException("草稿已过期或状态不符");
            Set<String> ids = new HashSet<>();
            for (var chunk : snapshot.path("chunks")) ids.add(chunk.path("sourceId").asText());
            if (!draft.path("sourceRefs").isArray() || draft.path("sourceRefs").isEmpty()
                    || items(draft.path("sourceRefs")).stream().anyMatch(n -> !ids.contains(n.asText())))
                throw new IOException("INVALID_DRAFT · 来源未包含在快照中");
            return new Review.Draft(draft.path("relativeTestPath").asText(),draft.path("code").asText(),
                    draft.path("draftHash").asText());
        }
    }
    JsonNode submitRun(String base, edu.devcheck.local.MavenRunner.Run run, Consent consent)
            throws IOException, InterruptedException {
        try {
            return request(base+"/runs",run,"",consent);
        } catch (HttpTimeoutException timeout) {
            if (fixture) throw timeout;
            // The transaction may already have committed. Never replay consent or submit the upload twice.
            String pending = "上传超时，暂未确认结果。请在验收报告中核对运行 " + run.runId();
            JsonNode saved;
            try {
                saved = request(base+"/acceptance-reports?runId="+id(run.runId()),null,"");
            } catch (IOException unavailable) {
                throw new IOException(pending);
            }
            if (!saved.isArray() || saved.isEmpty()
                    || items(saved).stream().anyMatch(r -> !run.runId().equals(r.path("runId").asText())
                            || !run.snapshotId().equals(r.path("snapshotId").asText())))
                throw new IOException(pending);
            return saved;
        }
    }
    State load(String project) throws Exception {
        String base = path(project);
        var state = get(base);
        String sid = state.path("latestSnapshotId").asText("");
        return new State(project,state,get(base+"/mappings"),get(base+"/drafts"),
                sid.isBlank() ? JSON.nullNode() : get(base+"/snapshots/"+id(sid)));
    }
    void snapshot(State state, Workspace.Selection preview) throws Exception {
        var manifest = preview.manifest().files().entrySet().stream()
                .map(e -> Map.of("path",e.getKey(),"sha256",e.getValue())).toList();
        post(state.base()+"/snapshots", Map.of("manifest",manifest,"chunks",preview.chunks()));
    }
    JsonNode changeHistory(String base, String sample) throws Exception {
        JsonNode list=request(base+"/change-reports",null,sample);
        if (!list.isArray()) throw new IOException("变更历史格式错误");
        for (var report:list) ChangeReport.checkShape(report);
        return list;
    }

    JsonNode analyzeChanges(String base, JsonNode payload, Consent consent,
                            String sample, BooleanSupplier cancelled) throws Exception {
        if (cancelled.getAsBoolean()) throw new InterruptedException();
        if (fixture && (!payload.isEmpty() || consent!=null))
            throw new IOException("固定样例禁止提交本地变更或授权");
        if (!fixture && items(payload.path("changes")).stream().anyMatch(ChangeReport::active) && consent==null)
            throw new IOException("请先授权本次变更建议");
        var job=request(base+"/change-jobs",payload,"",consent);
        String jobId=job.path("jobId").asText();
        if (jobId.isBlank() || !"CHANGE".equals(job.path("kind").asText()))
            throw new IOException("变更作业响应不完整");
        long until=System.nanoTime()+Duration.ofSeconds(65).toNanos();
        while (!cancelled.getAsBoolean() && System.nanoTime()<until) {
            var status=request("/jobs/"+id(jobId),null,sample);
            if (cancelled.getAsBoolean() || System.nanoTime()>=until) break;
            if (!"CHANGE".equals(status.path("kind").asText())
                    || (!fixture && !jobId.equals(status.path("jobId").asText())))
                throw new IOException("变更作业不匹配，结果已忽略");
            switch (status.path("status").asText()) {
                case "RUNNING","QUEUED" -> Thread.sleep(350);
                case "SUCCEEDED" -> {
                    var result=status.path("changeReport");
                    ChangeReport.checkShape(result);
                    if (!fixture) ChangeReport.checkBinding(payload,result);
                    return result;
                }
                case "TIMEOUT" -> throw new IOException("MODEL_TIMEOUT · 变更分析超时，保留本地事实");
                case "CANCELLED" -> throw new IOException("服务已取消本次变更作业");
                default -> throw new IOException("变更作业失败，请检查服务或授权后重试");
            }
        }
        throw new IOException(cancelled.getAsBoolean()?"已取消等待":"变更作业等待超时，可查询历史");
    }

    static String draftFailure(String code) {
        if ("INVALID_DRAFT".equals(code))
            return "INVALID_DRAFT · 草稿格式、引用或 JUnit 5 源码校验未通过，未写入文件";
        if (code.matches("MODEL_HTTP_[1-5][0-9]{2}")) {
            int http = Integer.parseInt(code.substring("MODEL_HTTP_".length()));
            return "生成草稿失败 · " + ModelProbe.result(http, new byte[0]);
        }
        return "草稿作业失败，请检查服务";
    }

    JsonNode draft(State state,String ac,BooleanSupplier cancelled,String scenario) throws Exception {
        return draft(state,ac,cancelled,scenario,null);
    }
    JsonNode draft(State state,String ac,BooleanSupplier cancelled,String scenario,Consent consent) throws Exception {
        var ref = state.ref(ac);
        state.context();
        if (ref.revision()==0) throw new IOException("请先保存验收条件");
        var job = request(state.base()+"/draft-jobs",Map.of("acId",ac,"revision",ref.revision(),
                "snapshotId",state.sid(),"idempotencyKey",UUID.randomUUID().toString()),"",consent);
        long deadline = System.nanoTime()+Duration.ofSeconds(65).toNanos();
        while (!cancelled.getAsBoolean() && System.nanoTime()<deadline) {
            var status = request("/jobs/"+id(job.path("jobId").asText()),null,scenario);
            switch (status.path("status").asText()) {
                case "SUCCEEDED" -> {
                    var draft = status.path("draft");
                    if (!draft.path("acId").asText().equals(ac)) throw new IOException("INVALID_DRAFT");
                    state.checkedDraft(draft);
                    return draft;
                }
                case "RUNNING","QUEUED" -> Thread.sleep(450);
                case "TIMEOUT" -> throw new IOException("MODEL_TIMEOUT");
                default -> throw new IOException(draftFailure(status.at("/error/code").asText()));
            }
        }
        throw new IOException(cancelled.getAsBoolean()?"CANCELLED":"MODEL_TIMEOUT");
    }
}
