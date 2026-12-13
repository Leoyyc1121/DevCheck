package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.local.Workspace;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

/** Extra M1 contract check. Run on the disposable WorkbenchIT database only. */
public class M1RoundTrip {
    private static final Api api = new Api(8080, false);
    private static final Path data = Path.of("devcheck-desktop/target/workflow");
    private static final String ac = "AC-PRICE-01";

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static JsonNode readRun(String mode, int count) throws Exception {
        var dir = data.resolve(mode);
        var run = Api.JSON.readTree(dir.resolve("run.json").toFile());
        check(run.path("complete").asBoolean() && run.path("exitCode").asInt(-1)==0
                && run.path("runStatus").asText().equals("FINISHED"), "Maven run");
        check(run.required("sourceHashBefore").equals(run.required("sourceHashAfter"))
                && run.required("testHashBefore").equals(run.required("testHashAfter"))
                && run.required("testHashBefore").equals(run.required("testSuiteHash")), "changed inputs");
        check(run.required("reports").size()==count, "report count");
        for (var report : run.required("reports")) {
            var name = Path.of(report.required("path").asText()).getFileName();
            byte[] bytes = Files.readAllBytes(dir.resolve(name));
            String hash = ContentHashes.sha256(bytes);
            check(hash.equals(report.required("sha256").asText()) && Arrays.equals(bytes,
                    report.required("xml").asText().getBytes(java.nio.charset.StandardCharsets.UTF_8)), "XML bytes");
            System.out.println(mode+" "+name+" sha256="+hash);
        }
        return run;
    }

    private static void checkTime(JsonNode run, JsonNode report, String field) {
        var start = Instant.parse(run.required(field).asText());
        var saved = Instant.parse(report.required(field).asText());
        long delta = Duration.between(start,saved).abs().toNanos();
        System.out.println(field+" runner="+start+" read="+saved+" deltaNs="+delta);
        // PostgreSQL stores instants at microsecond precision.
        check(delta < 1000, field);
    }

    public static void main(String[] args) throws Exception {
        check(args.length==1 && (args[0].equals("scripted") || args[0].equals("afterRestart")), "mode");
        boolean write = args[0].equals("scripted");
        var run = readRun("real", 1);
        if (!write) readRun("fixture", 2);
        String sid = run.required("snapshotId").asText();
        var ws = new Workspace(Path.of("demo"));
        Api.State state = null;
        for (var project : api.projects()) {
            if (!"DevCheck integration".equals(project.path("name").asText())) continue;
            var candidate = api.load(project.required("projectId").asText());
            if (candidate.sid().equals(sid)) state = candidate;
        }
        check(state!=null && state.ref(ac).revision()==2 && state.ref(ac).mappingVersion()==2,"r2/v2");
        check(state.hash().equals(run.required("sourceHashBefore").asText())
                && ws.snapshot(Workspace.Scope.SOURCE).hash().equals(state.hash()),"source manifest");
        String base = state.base();
        System.out.println(args[0]+" snapshot="+sid+" source="+state.hash()+" suite="+run.required("testSuiteHash"));
        if (write) {
            var pending = api.draft(state,ac,()->false,"");
            check(pending.path("status").asText().equals("REVIEW_REQUIRED"),"review required");
            Files.writeString(data.resolve("draft-id.txt"),pending.required("draftId").asText());
            ObjectNode stale = run.deepCopy();
            stale.put("runId", UUID.randomUUID().toString());
            ((ObjectNode)stale.at("/criteria/0")).put("mappingVersion",1);
            try {
                api.post(base+"/runs",stale);
                throw new AssertionError("stale v1 accepted");
            } catch (IOException conflict) {
                check(conflict.getMessage().contains("409"),"expected 409: "+conflict.getMessage());
                System.out.println("stale mapping v1 HTTP 409");
            }
            var first = api.post(base+"/runs",run);
            var again = api.post(base+"/runs",run);
            check(first.size()==1 && first.at("/0/evidenceIds").size()==1
                    && first.at("/0/evidenceIds").equals(again.at("/0/evidenceIds")), "replay");
            System.out.println("scripted test handler only: replay reused evidence");
        }
        String draftId = Files.readString(data.resolve("draft-id.txt"));
        var current = api.load(state.project());
        var draft = Api.items(current.drafts()).stream()
                .filter(d->draftId.equals(d.path("draftId").asText())).findFirst().orElseThrow();
        var approvedForPreview = current.checkedDraft(draft);
        check(ContentHashes.utf8(approvedForPreview.code()).equals(approvedForPreview.hash()),"draft hash");
        System.out.println("draft="+draftId+" REVIEW_REQUIRED refs and digest OK (no write or execution)");
        var reports = api.get(base+"/acceptance-reports?runId="+Api.id(run.required("runId").asText()));
        check(reports.size()==1,"one persisted report");
        var report = reports.get(0);
        check(report.required("runId").equals(run.required("runId")) && ac.equals(report.path("acId").asText())
                && current.reportCurrent(report,ws),"report metadata");
        checkTime(run,report,"startedAt");
        checkTime(run,report,"endedAt");
        System.out.println("PASS "+args[0]+" run="+report.get("runId")+" revision=2 mappingVersion=2");
    }
}
