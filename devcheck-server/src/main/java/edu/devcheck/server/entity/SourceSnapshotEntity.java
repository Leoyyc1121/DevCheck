package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Immutable source snapshot entity storing explicit manifest, SHA-256 content hashes, and selected chunks.
 */
@Entity
@Table(name = "source_snapshots")
public class SourceSnapshotEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "manifest_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String manifestJson;

    @Column(name = "content_hashes_sha256", length = 64, nullable = false, updatable = false)
    private String contentHashesSha256;

    @Column(name = "selected_chunks_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String selectedChunksJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SourceSnapshotEntity() {
    }

    public SourceSnapshotEntity(String id, String projectId, String manifestJson,
                                String contentHashesSha256, String selectedChunksJson, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.manifestJson = manifestJson;
        this.contentHashesSha256 = contentHashesSha256;
        this.selectedChunksJson = selectedChunksJson;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getManifestJson() {
        return manifestJson;
    }

    public String getContentHashesSha256() {
        return contentHashesSha256;
    }

    public String getSelectedChunksJson() {
        return selectedChunksJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
