package edu.devcheck.server.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.util.List;

/**
 * Immutable wire DTO records strictly aligned with devcheck-contracts/src/main/resources/openapi.json.
 */
public final class ApiDtos {
    private ApiDtos() {
    }

    @JsonPropertyOrder({"code", "message", "requestId"})
    public record ErrorDto(String code, String message, String requestId) {
    }

    @JsonPropertyOrder({"status", "mode"})
    public record HealthDto(String status, String mode) {
    }

    public record ProjectInputDto(String name) {
    }

    @JsonPropertyOrder({"projectId", "name", "createdAt"})
    public record ProjectDto(String projectId, String name, String createdAt) {
    }

    @JsonPropertyOrder({"project", "criteria", "latestSnapshotId"})
    public record ProjectStateDto(
            ProjectDto project,
            List<CriterionDto> criteria,
            @JsonInclude(JsonInclude.Include.NON_NULL) String latestSnapshotId) {
        public ProjectStateDto {
            criteria = criteria == null ? List.of() : List.copyOf(criteria);
        }
    }

    @JsonPropertyOrder({"acId", "text", "expectedRevision", "selectedPaths"})
    public record CriterionInputDto(
            String acId,
            String text,
            int expectedRevision,
            List<String> selectedPaths) {
        public CriterionInputDto {
            selectedPaths = selectedPaths == null ? List.of() : List.copyOf(selectedPaths);
        }
    }

    @JsonPropertyOrder({"acId", "revision", "text", "selectedPaths"})
    public record CriterionDto(
            String acId,
            int revision,
            String text,
            List<String> selectedPaths) {
        public CriterionDto {
            selectedPaths = selectedPaths == null ? List.of() : List.copyOf(selectedPaths);
        }
    }

    @JsonPropertyOrder({"path", "sha256"})
    public record SourceFileDto(String path, String sha256) {
    }

    @JsonPropertyOrder({"sourceId", "path", "startLine", "text"})
    public record SourceChunkDto(String sourceId, String path, int startLine, String text) {
    }

    @JsonPropertyOrder({"manifest", "chunks"})
    public record SnapshotInputDto(List<SourceFileDto> manifest, List<SourceChunkDto> chunks) {
        public SnapshotInputDto {
            manifest = manifest == null ? List.of() : List.copyOf(manifest);
            chunks = chunks == null ? List.of() : List.copyOf(chunks);
        }
    }

    @JsonPropertyOrder({"snapshotId", "manifest", "chunks"})
    public record SnapshotDto(String snapshotId, List<SourceFileDto> manifest, List<SourceChunkDto> chunks) {
        public SnapshotDto {
            manifest = manifest == null ? List.of() : List.copyOf(manifest);
            chunks = chunks == null ? List.of() : List.copyOf(chunks);
        }
    }

    @JsonPropertyOrder({"snapshotId", "acId", "revision", "idempotencyKey"})
    public record DraftJobDto(String snapshotId, String acId, int revision, String idempotencyKey) {
    }

    @JsonPropertyOrder({
            "draftId", "snapshotId", "acId", "revision", "status",
            "relativeTestPath", "code", "draftHash", "sourceRefs"
    })
    public record DraftDto(
            String draftId,
            String snapshotId,
            String acId,
            int revision,
            String status,
            String relativeTestPath,
            String code,
            String draftHash,
            List<String> sourceRefs) {
        public DraftDto {
            sourceRefs = sourceRefs == null ? List.of() : List.copyOf(sourceRefs);
        }
    }

    @JsonPropertyOrder({"jobId", "status", "kind", "draft", "changeReport", "error"})
    public record JobDto(
            String jobId,
            String status,
            String kind,
            @JsonInclude(JsonInclude.Include.NON_NULL) DraftDto draft,
            @JsonInclude(JsonInclude.Include.NON_NULL) ChangeReportDto changeReport,
            @JsonInclude(JsonInclude.Include.NON_NULL) ErrorDto error) {
    }

    @JsonPropertyOrder({"acId", "revision", "requiredTestcaseKeys", "reviewer"})
    public record MappingDto(
            String acId,
            int revision,
            List<String> requiredTestcaseKeys,
            String reviewer,
            Integer mappingVersion) {
        public MappingDto(String acId, int revision, List<String> keys, String reviewer) {
            this(acId, revision, keys, reviewer, null);
        }

        public MappingDto {
            requiredTestcaseKeys = requiredTestcaseKeys == null ? List.of() : List.copyOf(requiredTestcaseKeys);
        }
    }

    @JsonPropertyOrder({"path", "sha256", "xml"})
    public record ReportFileDto(String path, String sha256, String xml) {
    }

    @JsonPropertyOrder({"acId", "revision"})
    public record CriterionRefDto(String acId, int revision, Integer mappingVersion) {
        public CriterionRefDto(String acId, int revision) {
            this(acId, revision, null);
        }
    }

    public record ChangeCriterionDto(String acId, int revision) {
    }

    @JsonPropertyOrder({
            "runId", "snapshotId", "testSuiteHash", "sourceHashBefore", "sourceHashAfter",
            "testHashBefore", "testHashAfter", "complete", "exitCode", "runStatus", "criteria", "reports"
    })
    public record TestRunDto(
            String runId,
            String snapshotId,
            String testSuiteHash,
            String sourceHashBefore,
            String sourceHashAfter,
            String testHashBefore,
            String testHashAfter,
            boolean complete,
            int exitCode,
            String runStatus,
            List<CriterionRefDto> criteria,
            List<ReportFileDto> reports,
            Instant startedAt,
            Instant endedAt) {
        public TestRunDto(String runId, String snapshotId, String testSuiteHash,
                          String sourceHashBefore, String sourceHashAfter, String testHashBefore,
                          String testHashAfter, boolean complete, int exitCode, String runStatus,
                          List<CriterionRefDto> criteria, List<ReportFileDto> reports) {
            this(runId, snapshotId, testSuiteHash, sourceHashBefore, sourceHashAfter,
                    testHashBefore, testHashAfter, complete, exitCode, runStatus, criteria, reports, null, null);
        }

        public TestRunDto {
            criteria = criteria == null ? List.of() : List.copyOf(criteria);
            reports = reports == null ? List.of() : List.copyOf(reports);
        }
    }

    @JsonPropertyOrder({
            "runId", "snapshotId", "acId", "revision", "status", "reasonCodes", "evidenceIds", "explanation"
    })
    public record AcceptanceReportDto(
            String runId,
            String snapshotId,
            String acId,
            int revision,
            String status,
            List<String> reasonCodes,
            List<String> evidenceIds,
            String explanation,
            Integer mappingVersion,
            Instant startedAt,
            Instant endedAt,
            String testSuiteHash) {
        public AcceptanceReportDto {
            reasonCodes = reasonCodes == null ? List.of() : List.copyOf(reasonCodes);
            evidenceIds = evidenceIds == null ? List.of() : List.copyOf(evidenceIds);
        }
    }

    @JsonPropertyOrder({"changeId", "path", "type", "layers", "oldPath", "sourceRefs"})
    public record ChangeFactDto(
            String changeId,
            String path,
            String type,
            List<String> layers,
            @JsonInclude(JsonInclude.Include.NON_NULL) String oldPath,
            List<String> sourceRefs) {
        public ChangeFactDto {
            layers = layers == null ? List.of() : List.copyOf(layers);
            sourceRefs = sourceRefs == null ? List.of() : List.copyOf(sourceRefs);
        }
    }

    @JsonPropertyOrder({"impactId", "path", "reason", "sourceRefs"})
    public record ImpactDto(
            String impactId,
            String path,
            String reason,
            List<String> sourceRefs) {
        public ImpactDto {
            sourceRefs = sourceRefs == null ? List.of() : List.copyOf(sourceRefs);
        }
    }

    @JsonPropertyOrder({
            "baselineCommitSha", "workingTreeSnapshotId", "idempotencyKey", "changes", "impacts", "sources"
    })
    public record ChangeJobDto(
            String baselineCommitSha,
            String workingTreeSnapshotId,
            String idempotencyKey,
            List<ChangeFactDto> changes,
            List<ImpactDto> impacts,
            List<SourceChunkDto> sources,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ChangeCriterionDto> criteria) {
        public ChangeJobDto(String baselineCommitSha, String workingTreeSnapshotId, String idempotencyKey,
                            List<ChangeFactDto> changes, List<ImpactDto> impacts, List<SourceChunkDto> sources) {
            this(baselineCommitSha, workingTreeSnapshotId, idempotencyKey, changes, impacts, sources, List.of());
        }

        public ChangeJobDto {
            criteria = criteria == null ? List.of() : List.copyOf(criteria);
            changes = changes == null ? List.of() : List.copyOf(changes);
            impacts = impacts == null ? List.of() : List.copyOf(impacts);
            sources = sources == null ? List.of() : List.copyOf(sources);
        }
    }

    @JsonPropertyOrder({"text", "sourceRefs"})
    public record SuggestionDto(String text, List<String> sourceRefs) {
        public SuggestionDto {
            sourceRefs = sourceRefs == null ? List.of() : List.copyOf(sourceRefs);
        }
    }

    @JsonPropertyOrder({
            "reportId", "baselineCommitSha", "workingTreeSnapshotId", "changes", "impacts", "suggestedChecks"
    })
    public record ChangeReportDto(
            String reportId,
            String baselineCommitSha,
            String workingTreeSnapshotId,
            List<ChangeFactDto> changes,
            List<ImpactDto> impacts,
            List<SuggestionDto> suggestedChecks,
            List<SourceChunkDto> sources,
            List<ChangeCriterionDto> criteria) {
        public ChangeReportDto {
            sources = List.copyOf(sources);
            criteria = List.copyOf(criteria);
            changes = changes == null ? List.of() : List.copyOf(changes);
            impacts = impacts == null ? List.of() : List.copyOf(impacts);
            suggestedChecks = suggestedChecks == null ? List.of() : List.copyOf(suggestedChecks);
        }
    }
}
