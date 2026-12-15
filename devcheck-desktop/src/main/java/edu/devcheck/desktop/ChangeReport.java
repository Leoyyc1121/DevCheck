package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.local.*;
import java.io.IOException;
import java.util.*;

import static edu.devcheck.desktop.Api.items;

/** Check the archived evidence, never resolve a report path against today's file system. */
final class ChangeReport {
    private ChangeReport() {}

    static JsonNode request(ChangeSet changes,List<DiffFacts.CriterionRef> selected) throws IOException {
        // One key per explicit comparison. Transport retries reuse the stored preview,
        // while a fresh comparison may recover from an already archived failed attempt.
        return request(changes,selected,"chgjob-"+UUID.randomUUID());
    }

    static JsonNode request(ChangeSet changes,List<DiffFacts.CriterionRef> selected,String previewKey) throws IOException {
        var data=(com.fasterxml.jackson.databind.node.ObjectNode)changes.toChangeJobJson(previewKey,selected);
        // DEV-006 omits an empty optional list. An explicit [] prevents implicit selection of every AC.
        if (selected.isEmpty()) data.putArray("criteria");
        return data;
    }

    static boolean active(JsonNode change) {
        return Set.of("ADDED","MODIFIED","DELETED","RENAMED").contains(change.path("type").asText());
    }

    record History(List<JsonNode> reports,int rejected) {}

    static History history(JsonNode list) throws IOException {
        if (!list.isArray()) throw new IOException("变更历史格式错误");
        List<JsonNode> reports=new ArrayList<>();
        for (var report:list) {
            try {
                checkShape(report);
                reports.add(report);
            } catch (IOException damaged) {
                // A bad reference invalidates this report, not its neighbours.
            }
        }
        return new History(List.copyOf(reports),list.size()-reports.size());
    }

    static void checkShape(JsonNode report) throws IOException {
        if (report.path("reportId").asText().isBlank() || !report.path("suggestedChecks").isArray()
                || !report.path("baselineCommitSha").asText().matches("[a-f0-9]{40}")
                || report.path("workingTreeSnapshotId").asText().isBlank())
            throw new IOException("变更报告缺少版本或结果");
        try { DiffFacts.validatePayloadIntegrity(report,true); }
        catch (IOException | IllegalArgumentException invalid) { throw new IOException("报告引用或来源无效，无法核对证据"); }
    }

    static void checkBinding(JsonNode request,JsonNode result) throws IOException {
        for (String field:List.of("baselineCommitSha","workingTreeSnapshotId","changes","impacts","sources","criteria")) {
            if (field.equals("criteria") && request.path(field).isEmpty() && !result.has(field)) continue;
            if (!request.path(field).equals(result.path(field)))
                throw new IOException("变更报告与本次基准、快照或条件不匹配");
        }
        if (!validSuggestions(result)) throw new IOException("建议状态或依据不符，保留本地事实");
    }

    static String notRequestedSummary(JsonNode report) {
        return items(report.path("changes")).stream().anyMatch(ChangeReport::active)
                ? "保留改动事实 · 未请求模型建议" : "无净变化 · 未调用模型";
    }

    // Old archives predate the server-side direction guard. Recheck pinned sources without changing history.
    static boolean directionRejected(JsonNode report) {
        if ("UNVERIFIED_DIRECTION".equals(report.path("suggestionReason").asText())) return true;
        for (var check:report.path("suggestedChecks")) {
            var ids=items(check.path("changeIds")).stream().map(JsonNode::asText).toList();
            var refs=items(check.path("sourceRefs")).stream().map(JsonNode::asText).toList();
            for (var change:report.path("changes")) {
                if (!ids.contains(change.path("changeId").asText())) continue;
                var boundary=ChangeNarrative.boundary(report,change);
                if (boundary.isEmpty()) continue;
                var text=check.path("text").asText();
                var reason=check.path("reason").asText();
                if (check.hasNonNull("overview")) {
                    var overview=check.path("overview");
                    if (!boundary.get().permitsOverview(refs,text,reason,overview.path("architecture").asText()))
                        return true;
                    for (var line:overview.path("functionality"))
                        if (!boundary.get().permitsOverview(refs,line.asText())) return true;
                } else if (!boundary.get().permits(refs,text,reason)) return true;
            }
        }
        return false;
    }

    static boolean validSuggestions(JsonNode report) {
        Set<String> active=new HashSet<>();
        for (var item:report.path("changes")) if (active(item)) active.add(item.path("changeId").asText());
        var checks=report.path("suggestedChecks");
        String status=report.path("suggestionStatus").asText();
        // A backend may archive real changes without consent to request AI advice.
        if ("NOT_REQUESTED".equals(status)) return checks.isArray() && checks.isEmpty();
        if (active.isEmpty()) return false;
        if ("UNAVAILABLE".equals(status)) return checks.isEmpty();
        if (!"AVAILABLE".equals(status) || checks.isEmpty() || !report.path("sources").isArray()) return false;
        for (var check:checks) {
            if (check.path("reason").asText().isBlank() || check.path("changeIds").isEmpty()
                    || !check.path("possibleImpactIds").isArray() || check.path("sourceRefs").isEmpty()) return false;
            for (var id:check.path("changeIds")) if (!active.contains(id.asText())) return false;
            if (check.hasNonNull("overview")) {
                var overview=check.path("overview");
                var summaries=overview.path("functionality");
                var sourced=items(report.path("changes")).stream().filter(ChangeReport::active)
                        .filter(c->!c.path("sourceRefs").isEmpty()).toList();
                if (checks.size()!=1 || !summaries.isArray() || summaries.size()!=sourced.size()
                        || check.path("changeIds").size()!=sourced.size()
                        || !overview.path("architecture").isTextual()
                        || overview.path("architecture").asText().isBlank()) return false;
                var refs=new HashSet<>(items(check.path("sourceRefs")));
                for (int i=0;i<sourced.size();i++) {
                    var fact=sourced.get(i);
                    if (!summaries.get(i).isTextual() || summaries.get(i).asText().isBlank()
                            || !fact.path("changeId").equals(check.path("changeIds").path(i))
                            || !refs.containsAll(items(fact.path("sourceRefs")))) return false;
                }
            }
        }
        return !directionRejected(report);
    }

    static boolean criteriaCurrent(JsonNode payload, Api.State current) {
        if (!payload.path("criteria").isArray()) return false;
        return items(payload.path("criteria")).stream().allMatch(c -> c.path("revision").asInt()>0
                && current.ac(c.path("acId").asText()).path("revision").asInt()==c.path("revision").asInt());
    }

    static String freshness(JsonNode report, Api.State current, Workspace disk) throws InterruptedException {
        if (!report.path("sources").isArray() || !report.path("criteria").isArray())
            return "旧版 · 版本或来源缺失，仅供追溯";
        try {
            var now=new GitAnalyzer().compareToWorktree(disk,report.path("baselineCommitSha").asText());
            if (!now.workingTreeSnapshotId().equals(report.path("workingTreeSnapshotId").asText()))
                return "过期 · 工作区已变更";
        } catch (IOException e) { return "无法核对原基准 · 仅供追溯"; }
        if (report.path("criteria").isEmpty()) return "工作区版本一致";
        return criteriaCurrent(report,current) ? "工作区与条件版本一致" : "过期 · 验收条件已变更";
    }
}
