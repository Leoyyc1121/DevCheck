package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Immutable TestRun record storing run integrity metadata, pre/post hashes, and request fingerprint.
 */
@Entity
@Table(name = "test_runs")
public class TestRunEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "snapshot_id", length = 128, nullable = false, updatable = false)
    private String snapshotId;

    @Column(name = "test_suite_hash", length = 64, nullable = false, updatable = false)
    private String testSuiteHash;

    @Column(name = "source_hash_before", length = 64, nullable = false, updatable = false)
    private String sourceHashBefore;

    @Column(name = "source_hash_after", length = 64, nullable = false, updatable = false)
    private String sourceHashAfter;

    @Column(name = "test_hash_before", length = 64, nullable = false, updatable = false)
    private String testHashBefore;

    @Column(name = "test_hash_after", length = 64, nullable = false, updatable = false)
    private String testHashAfter;

    @Column(name = "complete", nullable = false, updatable = false)
    private boolean complete;

    @Column(name = "exit_code", nullable = false, updatable = false)
    private int exitCode;

    @Column(name = "run_status", length = 32, nullable = false, updatable = false)
    private String runStatus;

    @Column(name = "criteria_refs_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String criteriaRefsJson;

    @Column(name = "request_fingerprint", length = 64, nullable = false, updatable = false)
    private String requestFingerprint;

    @Column(name = "started_at", updatable = false)
    private Instant startedAt;

    @Column(name = "ended_at", updatable = false)
    private Instant endedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TestRunEntity() {
    }

    public TestRunEntity(String id, String projectId, String snapshotId, String testSuiteHash,
                         String sourceHashBefore, String sourceHashAfter,
                         String testHashBefore, String testHashAfter,
                         boolean complete, int exitCode, String runStatus,
                         String criteriaRefsJson, String requestFingerprint,
                         Instant startedAt, Instant endedAt, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.snapshotId = snapshotId;
        this.testSuiteHash = testSuiteHash;
        this.sourceHashBefore = sourceHashBefore;
        this.sourceHashAfter = sourceHashAfter;
        this.testHashBefore = testHashBefore;
        this.testHashAfter = testHashAfter;
        this.complete = complete;
        this.exitCode = exitCode;
        this.runStatus = runStatus;
        this.criteriaRefsJson = criteriaRefsJson;
        this.requestFingerprint = requestFingerprint;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getSnapshotId() {
        return snapshotId;
    }

    public String getTestSuiteHash() {
        return testSuiteHash;
    }

    public String getSourceHashBefore() {
        return sourceHashBefore;
    }

    public String getSourceHashAfter() {
        return sourceHashAfter;
    }

    public String getTestHashBefore() {
        return testHashBefore;
    }

    public String getTestHashAfter() {
        return testHashAfter;
    }

    public boolean isComplete() {
        return complete;
    }

    public int getExitCode() {
        return exitCode;
    }

    public String getRunStatus() {
        return runStatus;
    }

    public String getCriteriaRefsJson() {
        return criteriaRefsJson;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
