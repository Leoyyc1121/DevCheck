package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Immutable sanitized AuditEvent written atomically in the same short transaction as its domain result.
 */
@Entity
@Table(name = "audit_events")
public class AuditEventEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "job_id", length = 128, updatable = false)
    private String jobId;

    @Column(name = "action", length = 128, nullable = false, updatable = false)
    private String action;

    @Column(name = "sanitized_outcome", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String sanitizedOutcome;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditEventEntity() {
    }

    public AuditEventEntity(String id, String projectId, String jobId,
                            String action, String sanitizedOutcome, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.jobId = jobId;
        this.action = action;
        this.sanitizedOutcome = sanitizedOutcome;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getJobId() {
        return jobId;
    }

    public String getAction() {
        return action;
    }

    public String getSanitizedOutcome() {
        return sanitizedOutcome;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
