package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Immutable historical ChangeReport binding baseline commit SHA, working tree snapshot,
 * diff facts, possible impacts, suggested checks, and provenance source IDs.
 */
@Entity
@Table(name = "change_reports")
public class ChangeReportEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "job_id", length = 128, updatable = false)
    private String jobId;

    @Column(name = "baseline_commit_sha", length = 40, nullable = false, updatable = false)
    private String baselineCommitSha;

    @Column(name = "working_tree_snapshot_id", length = 128, nullable = false, updatable = false)
    private String workingTreeSnapshotId;

    @Column(name = "changes_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String changesJson;

    @Column(name = "impacts_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String impactsJson;

    @Column(name = "suggested_checks_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String suggestedChecksJson;

    @Column(name = "source_refs_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String sourceRefsJson;

    @Column(name = "model_name", length = 256, updatable = false)
    private String modelName;

    @Column(name = "suggestion_status", length = 32, updatable = false)
    private String suggestionStatus;

    @Column(name = "suggestion_reason", length = 128, updatable = false)
    private String suggestionReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ChangeReportEntity() {
    }

    public ChangeReportEntity(String id, String projectId, String jobId,
                              String baselineCommitSha, String workingTreeSnapshotId,
                              String changesJson, String impactsJson, String suggestedChecksJson,
                              String sourceRefsJson, String modelName, Instant createdAt,
                              String suggestionStatus, String suggestionReason) {
        this.suggestionStatus = suggestionStatus;
        this.suggestionReason = suggestionReason;
        this.id = id;
        this.projectId = projectId;
        this.jobId = jobId;
        this.baselineCommitSha = baselineCommitSha;
        this.workingTreeSnapshotId = workingTreeSnapshotId;
        this.changesJson = changesJson;
        this.impactsJson = impactsJson;
        this.suggestedChecksJson = suggestedChecksJson;
        this.sourceRefsJson = sourceRefsJson;
        this.modelName = modelName;
        this.createdAt = createdAt;
    }

    public String getSuggestionStatus() { return suggestionStatus; }
    public String getSuggestionReason() { return suggestionReason; }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getJobId() {
        return jobId;
    }

    public String getBaselineCommitSha() {
        return baselineCommitSha;
    }

    public String getWorkingTreeSnapshotId() {
        return workingTreeSnapshotId;
    }

    public String getChangesJson() {
        return changesJson;
    }

    public String getImpactsJson() {
        return impactsJson;
    }

    public String getSuggestedChecksJson() {
        return suggestedChecksJson;
    }

    public String getSourceRefsJson() {
        return sourceRefsJson;
    }

    public String getModelName() {
        return modelName;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
