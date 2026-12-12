package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * Bounded asynchronous AnalysisJob entity with optimistic locking and unique idempotency key per project + kind.
 */
@Entity
@Table(
        name = "analysis_jobs",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_jobs_project_type_idem",
                columnNames = {"project_id", "job_type", "idempotency_key"}
        )
)
public class AnalysisJobEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "job_type", length = 32, nullable = false, updatable = false)
    private String jobType;

    @Column(name = "idempotency_key", length = 256, nullable = false, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", length = 64, nullable = false, updatable = false)
    private String requestFingerprint;

    @Column(name = "request_payload_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String requestPayloadJson;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "draft_id", length = 128)
    private String draftId;

    @Column(name = "change_report_id", length = 128)
    private String changeReportId;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "error_request_id", length = 128)
    private String errorRequestId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected AnalysisJobEntity() {
    }

    public AnalysisJobEntity(String id, String projectId, String jobType, String idempotencyKey,
                             String requestFingerprint, String requestPayloadJson,
                             String status, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.jobType = jobType;
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint;
        this.requestPayloadJson = requestPayloadJson;
        this.status = status;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getJobType() {
        return jobType;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public String getRequestPayloadJson() {
        return requestPayloadJson;
    }

    public String getStatus() {
        return status;
    }

    public String getDraftId() {
        return draftId;
    }

    public String getChangeReportId() {
        return changeReportId;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getErrorRequestId() {
        return errorRequestId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getDeadlineAt() {
        return deadlineAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public long getVersion() {
        return version;
    }

    public void markRunning(Instant startedAt, Instant deadlineAt) {
        this.status = "RUNNING";
        this.startedAt = startedAt;
        this.deadlineAt = deadlineAt;
    }

    public void markDraftSucceeded(String draftId, Instant completedAt) {
        this.status = "SUCCEEDED";
        this.draftId = draftId;
        this.completedAt = completedAt;
        this.errorCode = null;
        this.errorMessage = null;
        this.errorRequestId = null;
    }

    public void markChangeReportSucceeded(String changeReportId, Instant completedAt) {
        this.status = "SUCCEEDED";
        this.changeReportId = changeReportId;
        this.completedAt = completedAt;
        this.errorCode = null;
        this.errorMessage = null;
        this.errorRequestId = null;
    }

    public void markFailed(String errorCode, String errorMessage, String errorRequestId, Instant completedAt) {
        this.status = "FAILED";
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.errorRequestId = errorRequestId;
        this.completedAt = completedAt;
    }

    public void markTimeout(String errorCode, String errorMessage, String errorRequestId, Instant completedAt) {
        this.status = "TIMEOUT";
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.errorRequestId = errorRequestId;
        this.completedAt = completedAt;
    }
}
