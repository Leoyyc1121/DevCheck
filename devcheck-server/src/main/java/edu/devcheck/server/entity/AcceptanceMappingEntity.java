package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(
        name = "acceptance_mappings",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_mapping_version",
                columnNames = {"project_id", "ac_id", "ac_revision", "mapping_version"}
        )
)
public class AcceptanceMappingEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "ac_id", length = 128, nullable = false, updatable = false)
    private String acId;

    @Column(name = "ac_revision", nullable = false, updatable = false)
    private int acRevision;

    @Column(name = "required_testcase_keys_json", columnDefinition = "TEXT", nullable = false)
    private String requiredTestcaseKeysJson;

    @Column(name = "reviewer", length = 256, nullable = false)
    private String reviewer;

    @Column(name = "reviewed_at", nullable = false)
    private Instant reviewedAt;

    @Column(name = "mapping_version", nullable = false, updatable = false)
    private int mappingVersion;

    public int getMappingVersion() {
        return mappingVersion;
    }

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected AcceptanceMappingEntity() {
    }

    public AcceptanceMappingEntity(String id, String projectId, String acId, int acRevision,
                                   String requiredTestcaseKeysJson, String reviewer, Instant reviewedAt, int mappingVersion) {
        this.mappingVersion = mappingVersion;
        this.id = id;
        this.projectId = projectId;
        this.acId = acId;
        this.acRevision = acRevision;
        this.requiredTestcaseKeysJson = requiredTestcaseKeysJson;
        this.reviewer = reviewer;
        this.reviewedAt = reviewedAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getAcId() {
        return acId;
    }

    public int getAcRevision() {
        return acRevision;
    }

    public String getRequiredTestcaseKeysJson() {
        return requiredTestcaseKeysJson;
    }

    public void setRequiredTestcaseKeysJson(String requiredTestcaseKeysJson) {
        this.requiredTestcaseKeysJson = requiredTestcaseKeysJson;
    }

    public String getReviewer() {
        return reviewer;
    }

    public void setReviewer(String reviewer) {
        this.reviewer = reviewer;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public long getVersion() {
        return version;
    }
}
