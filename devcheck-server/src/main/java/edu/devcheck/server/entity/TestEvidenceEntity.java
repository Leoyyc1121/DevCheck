package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Immutable TestEvidence record storing raw Surefire report XML, report hash, testcase key, and parse status.
 */
@Entity
@Table(name = "test_evidences")
public class TestEvidenceEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "run_id", length = 128, nullable = false, updatable = false)
    private String runId;

    @Column(name = "relative_report_path", length = 1024, nullable = false, updatable = false)
    private String relativeReportPath;

    @Column(name = "report_hash", length = 64, nullable = false, updatable = false)
    private String reportHash;

    @Column(name = "testcase_key", length = 512, updatable = false)
    private String testcaseKey;

    @Column(name = "raw_xml", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String rawXml;

    @Column(name = "parse_status", length = 64, nullable = false, updatable = false)
    private String parseStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TestEvidenceEntity() {
    }

    public TestEvidenceEntity(String id, String projectId, String runId, String relativeReportPath,
                              String reportHash, String testcaseKey, String rawXml,
                              String parseStatus, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.runId = runId;
        this.relativeReportPath = relativeReportPath;
        this.reportHash = reportHash;
        this.testcaseKey = testcaseKey;
        this.rawXml = rawXml;
        this.parseStatus = parseStatus;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getRunId() {
        return runId;
    }

    public String getRelativeReportPath() {
        return relativeReportPath;
    }

    public String getReportHash() {
        return reportHash;
    }

    public String getTestcaseKey() {
        return testcaseKey;
    }

    public String getRawXml() {
        return rawXml;
    }

    public String getParseStatus() {
        return parseStatus;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
