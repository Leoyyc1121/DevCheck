package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * Immutable versioned Acceptance Criterion entity (projectId + stableId + revision unique).
 */
@Entity
@Table(
        name = "acceptance_criteria",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_criteria_project_stable_rev",
                columnNames = {"project_id", "stable_id", "revision"}
        )
)
public class AcceptanceCriterionEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "stable_id", length = 128, nullable = false, updatable = false)
    private String stableId;

    @Column(name = "revision", nullable = false, updatable = false)
    private int revision;

    @Column(name = "text", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String text;

    @Column(name = "selected_files_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String selectedFilesJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AcceptanceCriterionEntity() {
    }

    public AcceptanceCriterionEntity(String id, String projectId, String stableId, int revision,
                                     String text, String selectedFilesJson, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.stableId = stableId;
        this.revision = revision;
        this.text = text;
        this.selectedFilesJson = selectedFilesJson;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getStableId() {
        return stableId;
    }

    public int getRevision() {
        return revision;
    }

    public String getText() {
        return text;
    }

    public String getSelectedFilesJson() {
        return selectedFilesJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
