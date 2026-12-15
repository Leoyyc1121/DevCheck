package edu.devcheck.server.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import edu.devcheck.server.dto.ApiDtos.AcceptanceReportDto;
import edu.devcheck.server.dto.ApiDtos.ModelAnalysisDto;
import edu.devcheck.server.entity.AcceptanceReportEntity;
import edu.devcheck.server.entity.TestRunEntity;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.spi.RunEvaluationHandler;
import edu.devcheck.server.support.DevCheckJson;
import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;

/**
 * Public repository port for immutable {@link AcceptanceReportEntity} records.
 */
@ApplicationScoped
public class AcceptanceReportRepository {
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private TransactionRunner tx;

    protected AcceptanceReportRepository() {
    }

    @Inject
    public AcceptanceReportRepository(TransactionRunner tx) {
        this.tx = tx;
    }

    public AcceptanceReportEntity persistInCurrentTx(EntityManager em,
                                                     String projectId,
                                                     TestRunEntity run,
                                                     int mappingVersion,
                                                     String snapshotId,
                                                     RunEvaluationHandler.EvaluatedReport evaluated) {
        AcceptanceReportEntity entity = new AcceptanceReportEntity(
                HashingAndSanitizer.newId("accreport"),
                projectId,
                run,
                mappingVersion,
                snapshotId,
                evaluated.acId(),
                evaluated.revision(),
                evaluated.status().name(),
                DevCheckJson.toJson(evaluated.reasonCodes()),
                DevCheckJson.toJson(evaluated.evidenceIds()),
                evaluated.explanation(),
                evaluated.explanationValidationStatus(),
                Instant.now());
        em.persist(entity);
        return entity;
    }

    public List<AcceptanceReportDto> findByFilters(String projectId,
                                                   String runIdOrNull,
                                                   String snapshotIdOrNull,
                                                   String acIdOrNull,
                                                   Integer revisionOrNull) {
        return tx.inRequiredTx(em -> {
            ProjectRepository.requireProject(em, projectId, LockModeType.NONE);
            StringBuilder jpql = new StringBuilder(
                    "SELECT r FROM AcceptanceReportEntity r WHERE r.projectId = :pid");
            if (runIdOrNull != null) {
                jpql.append(" AND r.runId = :rid");
            }
            if (snapshotIdOrNull != null) {
                jpql.append(" AND r.snapshotId = :sid");
            }
            if (acIdOrNull != null) {
                jpql.append(" AND r.acId = :aid");
            }
            if (revisionOrNull != null) {
                jpql.append(" AND r.acRevision = :rev");
            }
            jpql.append(" ORDER BY r.createdAt ASC, r.acId ASC, r.acRevision ASC");

            var query = em.createQuery(jpql.toString(), AcceptanceReportEntity.class)
                    .setParameter("pid", projectId);
            if (runIdOrNull != null) {
                query.setParameter("rid", runIdOrNull);
            }
            if (snapshotIdOrNull != null) {
                query.setParameter("sid", snapshotIdOrNull);
            }
            if (acIdOrNull != null) {
                query.setParameter("aid", acIdOrNull);
            }
            if (revisionOrNull != null) {
                query.setParameter("rev", revisionOrNull);
            }
            return query.getResultList().stream()
                    .map(AcceptanceReportRepository::toAcceptanceReportDto)
                    .toList();
        });
    }

    public static AcceptanceReportDto toAcceptanceReportDto(AcceptanceReportEntity entity) {
        return new AcceptanceReportDto(
                entity.getRunId(),
                entity.getSnapshotId(),
                entity.getAcId(),
                entity.getAcRevision(),
                entity.getDeterministicStatus(),
                DevCheckJson.fromJson(entity.getReasonCodesJson(), STRING_LIST_TYPE),
                DevCheckJson.fromJson(entity.getEvidenceIdsJson(), STRING_LIST_TYPE),
                entity.getExplanation(),
                entity.getMappingVersion(),
                entity.getMappingVersion() == null ? null : entity.getRun().getStartedAt(),
                entity.getMappingVersion() == null ? null : entity.getRun().getEndedAt(),
                entity.getRun().getTestSuiteHash(), modelAnalysis(entity));
    }

    // Keep the persisted transcript and old HTTP clients compatible. Legacy one-line
    // explanations are still readable in the evidence panel, but aren't new analysis.
    private static ModelAnalysisDto modelAnalysis(AcceptanceReportEntity entity) {
        if (!"VALIDATED_PROVIDER".equals(entity.getExplanationValidationStatus())) return null;
        String body = entity.getExplanation();
        String marker = "\n模型说明 · ";
        int start = body.lastIndexOf(marker);
        if (start < 0) return null;
        String[] parts = body.substring(start + marker.length()).split("\n建议 · ", -1);
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) return null;
        return new ModelAnalysisDto(parts[0], parts[1]);
    }
}
