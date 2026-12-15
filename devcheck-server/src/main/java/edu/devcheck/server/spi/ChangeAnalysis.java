package edu.devcheck.server.spi;

import edu.devcheck.ai.ChangeAdvice;
import edu.devcheck.ai.ChatClient;
import edu.devcheck.ai.ModelTasks;
import edu.devcheck.server.dto.ApiDtos.ChangeFactDto;
import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.SuggestionDto;
import edu.devcheck.server.dto.ApiDtos.SourceChunkDto;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.ServerConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.HttpHeaders;

import java.util.*;

/** CDI default is facts-only. A POST may instead supply a single-job instance with consent. */
@ApplicationScoped
public class ChangeAnalysis implements ChangeJobHandler {
    private final ModelTasks model;
    private final String unavailable;

    public ChangeAnalysis() { this(null, null); }

    ChangeAnalysis(ModelTasks model, String unavailable) {
        this.model = model;
        this.unavailable = unavailable;
    }

    public static ChangeJobHandler forRequest(HttpHeaders headers, String binding) {
        if (Boolean.getBoolean("devcheck.change.disabled") || ServerConfig.testHandlersEnabled()) return null;
        try {
            var authorized = ModelAccess.resolveRequest(headers, binding);
            return authorized == null ? null : new ChangeAnalysis(authorized, null);
        } catch (DevCheckApiException invalidConfig) {
            return new ChangeAnalysis(null, "MODEL_AUTH_UNAVAILABLE");
        }
    }

    private static boolean active(ChangeFactDto c) {
        return !"SKIPPED".equals(c.type()) && !"NO_NET_CHANGE".equals(c.type());
    }

    private static SourceChunkDto source(Map<String,SourceChunkDto> byId,String id) {
        var chunk=byId.get(id);
        if (chunk==null) throw DevCheckApiException.invalidInput("Change references an unknown source");
        return chunk;
    }

    private static void verifyChangeSource(ChangeFactDto change,SourceChunkDto chunk) {
        boolean rename="RENAMED".equals(change.type());
        String side=chunk.side();
        boolean samePath=chunk.path().equals(change.path());
        boolean oldPath=rename && chunk.path().equals(change.oldPath());
        // Legacy chunks carry no side. Do not infer one from the current tree.
        boolean valid=side==null ? samePath || oldPath : switch (side) {
            case "BASELINE" -> !"ADDED".equals(change.type()) && (rename ? oldPath : samePath);
            case "WORKTREE" -> !"DELETED".equals(change.type()) && samePath;
            default -> false;
        };
        if (!valid) throw DevCheckApiException.invalidInput("Change source path or side mismatch");
    }

    public static void validate(ChangeJobDto request) {
        Map<String,SourceChunkDto> byId=new HashMap<>();
        for (var chunk:request.sources()) {
            if (byId.putIfAbsent(chunk.sourceId(),chunk)!=null)
                throw DevCheckApiException.invalidInput("Duplicate change source ID");
        }
        Set<String> ids = new HashSet<>(), activeIds = new HashSet<>(), impacts = new HashSet<>();
        for (var change : request.changes()) {
            if (!ids.add(change.changeId()) || ("SKIPPED".equals(change.type()) != (change.skipReason() != null))) {
                throw DevCheckApiException.invalidInput("Invalid change ID or skip reason");
            }
            if (active(change)) activeIds.add(change.changeId());
            for (String ref:change.sourceRefs()) verifyChangeSource(change,source(byId,ref));
        }
        for (var impact : request.impacts()) {
            for (String ref:impact.sourceRefs()) {
                var chunk=source(byId,ref);
                // A 0.2 impact may cite the triggering change. A 0.3 edge cites its dependent.
                if (impact.changeIds()!=null && (!impact.path().equals(chunk.path())
                        || "BASELINE".equals(chunk.side())))
                    throw DevCheckApiException.invalidInput("Impact source path or side mismatch");
            }
            if (!impacts.add(impact.impactId()) || (impact.changeIds() != null &&
                    (!activeIds.containsAll(impact.changeIds()) || impact.changeIds().isEmpty()
                            || new HashSet<>(impact.changeIds()).size() != impact.changeIds().size()))) {
                throw DevCheckApiException.invalidInput("Invalid impact or triggering change ID");
            }
        }
        if (new HashSet<>(request.criteria()).size() != request.criteria().size()) {
            throw DevCheckApiException.invalidInput("Duplicate change criterion");
        }
    }

    @Override public Candidate analyze(Request<Input> job) throws InterruptedException {
        var input = job.input();
        var request = input.jobRequest();
        if (request.changes().stream().noneMatch(ChangeAnalysis::active))
            return facts(request, "NOT_REQUESTED", "NO_NET_CHANGE");
        if (model == null)
            return unavailable == null ? facts(request, "NOT_REQUESTED", "NO_CONSENT")
                    : facts(request, "UNAVAILABLE", unavailable);

        var changes = request.changes().stream().filter(ChangeAnalysis::active)
                .filter(c -> !c.sourceRefs().isEmpty())
                .map(c -> new ChangeAdvice.Change(c.changeId(), c.path(), c.type(), c.oldPath(), c.sourceRefs()))
                .toList();
        if (changes.isEmpty()) return facts(request, "UNAVAILABLE", "NO_SOURCED_CHANGES");
        var ids = new HashSet<String>();
        var sent = new HashSet<String>();
        changes.forEach(c -> { ids.add(c.changeId()); sent.addAll(c.sourceRefs()); });
        var impacts = request.impacts().stream()
                .filter(i -> i.changeIds() != null && ids.containsAll(i.changeIds()) && !i.sourceRefs().isEmpty())
                .map(i -> new ChangeAdvice.Impact(i.impactId(), i.path(), i.reason(), i.changeIds(), i.sourceRefs()))
                .toList();
        impacts.forEach(i -> sent.addAll(i.sourceRefs()));
        var sources = request.sources().stream().filter(s -> sent.contains(s.sourceId()))
                .map(s -> new ChangeAdvice.Source(s.sourceId(), s.path(), s.startLine(), s.text(), s.side())).toList();
        var criteria = input.criteria().stream()
                .map(ac -> new ChangeAdvice.Criterion(ac.acId(), ac.revision(), ac.text())).toList();
        var result = model.advise(new ChangeAdvice.Input(request.baselineCommitSha(),
                request.workingTreeSnapshotId(), changes, impacts, criteria, sources), job.deadline());
        var checks = result.checks().stream().map(c -> new SuggestionDto(c.text(), c.sourceRefs(),
                c.reason(), c.changeIds(), c.possibleImpactIds(), c.overview())).toList();
        return new Candidate(null, request.changes(), request.impacts(), checks, ChatClient.PROFILE,
                checks.isEmpty() ? "UNAVAILABLE" : "AVAILABLE", result.unavailableReason());
    }

    private static Candidate facts(ChangeJobDto job, String status, String reason) {
        return new Candidate(null, job.changes(), job.impacts(), List.of(), null, status, reason);
    }
}
