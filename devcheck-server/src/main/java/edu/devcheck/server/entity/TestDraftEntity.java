package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "test_drafts")
public class TestDraftEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "job_id", length = 128, updatable = false)
    private String jobId;

    @Column(name = "snapshot_id", length = 128, nullable = false, updatable = false)
    private String snapshotId;

    @Column(name = "ac_id", length = 128, nullable = false, updatable = false)
    private String acId;

    @Column(name = "ac_revision", nullable = false, updatable = false)
    private int acRevision;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "relative_test_path", length = 1024, nullable = false, updatable = false)
    private String relativeTestPath;

    @Column(name = "code", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String code;

    @Column(name = "draft_hash", length = 64, nullable = false, updatable = false)
    private String draftHash;

    @Column(name = "source_refs_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String sourceRefsJson;

    @Column(name = "model_name", length = 256, updatable = false)
    private String modelName;

    @Column(name = "provenance_json", columnDefinition = "TEXT", updatable = false)
    private String provenanceJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected TestDraftEntity() {
    }

    public TestDraftEntity(String id, String projectId, String jobId, String snapshotId,
                           String acId, int acRevision, String status, String relativeTestPath,
                           String code, String draftHash, String sourceRefsJson,
                           String modelName, String provenanceJson, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.jobId = jobId;
        this.snapshotId = snapshotId;
        this.acId = acId;
        this.acRevision = acRevision;
        this.status = status;
        this.relativeTestPath = relativeTestPath;
        this.code = code;
        this.draftHash = draftHash;
        this.sourceRefsJson = sourceRefsJson;
        this.modelName = modelName;
        this.provenanceJson = provenanceJson;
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

    public String getSnapshotId() {
        return snapshotId;
    }

    public String getAcId() {
        return acId;
    }

    public int getAcRevision() {
        return acRevision;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getRelativeTestPath() {
        return relativeTestPath;
    }

    public String getCode() {
        return code;
    }

    public String getDraftHash() {
        return draftHash;
    }

    public String getSourceRefsJson() {
        return sourceRefsJson;
    }

    public String getModelName() {
        return modelName;
    }

    public String getProvenanceJson() {
        return provenanceJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getVersion() {
        return version;
    }
}
