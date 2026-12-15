package edu.devcheck.server.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * Immutable verdict binding project, snapshot, AC revision, runId,
 * deterministic status, evidence IDs, and validated explanation.
 */
@Entity
@Table(
        name = "acceptance_reports",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_acc_report_run_ac",
                columnNames = {"project_id", "run_id", "ac_id", "ac_revision"}
        )
)
public class AcceptanceReportEntity {
    @Id
    @Column(name = "id", length = 128, nullable = false, updatable = false)
    private String id;

    @Column(name = "project_id", length = 128, nullable = false, updatable = false)
    private String projectId;

    @Column(name = "run_id", length = 128, nullable = false, updatable = false)
    private String runId;

    @ManyToOne(optional = false)
    @JoinColumn(name = "run_id", insertable = false, updatable = false)
    private TestRunEntity run;

    @Column(name = "mapping_version", updatable = false)
    private Integer mappingVersion;

    @Column(name = "snapshot_id", length = 128, nullable = false, updatable = false)
    private String snapshotId;

    @Column(name = "ac_id", length = 128, nullable = false, updatable = false)
    private String acId;

    @Column(name = "ac_revision", nullable = false, updatable = false)
    private int acRevision;

    @Column(name = "deterministic_status", length = 32, nullable = false, updatable = false)
    private String deterministicStatus;

    @Column(name = "reason_codes_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String reasonCodesJson;

    @Column(name = "evidence_ids_json", columnDefinition = "TEXT", nullable = false, updatable = false)
    private String evidenceIdsJson;

    @Column(name = "explanation", columnDefinition = "TEXT", nullable = false)
    private String explanation;

    @Column(name = "explanation_validation_status", length = 64, nullable = false)
    private String explanationValidationStatus;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AcceptanceReportEntity() {
    }

    public AcceptanceReportEntity(String id, String projectId, TestRunEntity run, Integer mappingVersion, String snapshotId,
                                  String acId, int acRevision, String deterministicStatus,
                                  String reasonCodesJson, String evidenceIdsJson,
                                  String explanation, String explanationValidationStatus,
                                  Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.run = run;
        this.runId = run.getId();
        this.mappingVersion = mappingVersion;
        this.snapshotId = snapshotId;
        this.acId = acId;
        this.acRevision = acRevision;
        this.deterministicStatus = deterministicStatus;
        this.reasonCodesJson = reasonCodesJson;
        this.evidenceIdsJson = evidenceIdsJson;
        this.explanation = explanation;
        this.explanationValidationStatus = explanationValidationStatus;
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

    public String getSnapshotId() {
        return snapshotId;
    }

    public String getAcId() {
        return acId;
    }

    public int getAcRevision() {
        return acRevision;
    }

    public String getDeterministicStatus() {
        return deterministicStatus;
    }

    public String getReasonCodesJson() {
        return reasonCodesJson;
    }

    public String getEvidenceIdsJson() {
        return evidenceIdsJson;
    }

    public TestRunEntity getRun() {
        return run;
    }

    public Integer getMappingVersion() {
        return mappingVersion;
    }

    public void acceptExplanation(String text) {
        this.explanation = this.explanation + "\n模型说明 · " + text;
        this.explanationValidationStatus = "VALIDATED_PROVIDER";
    }

    public String getExplanation() {
        return explanation;
    }

    public String getExplanationValidationStatus() {
        return explanationValidationStatus;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
