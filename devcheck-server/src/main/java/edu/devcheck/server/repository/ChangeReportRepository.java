package edu.devcheck.server.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import edu.devcheck.server.dto.ApiDtos.ChangeFactDto;
import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.ChangeReportDto;
import edu.devcheck.server.entity.AnalysisJobEntity;
import edu.devcheck.server.dto.ApiDtos.ImpactDto;
import edu.devcheck.server.dto.ApiDtos.SuggestionDto;
import edu.devcheck.server.entity.ChangeReportEntity;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.spi.ChangeJobHandler;
import edu.devcheck.server.support.DevCheckJson;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Public repository port for immutable historical {@link ChangeReportEntity} records.
 */
@ApplicationScoped
public class ChangeReportRepository {
    private static final TypeReference<List<ChangeFactDto>> CHANGE_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<ImpactDto>> IMPACT_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<SuggestionDto>> SUGGESTION_LIST_TYPE = new TypeReference<>() {};

    private TransactionRunner tx;

    protected ChangeReportRepository() {
    }

    @Inject
    public ChangeReportRepository(TransactionRunner tx) {
        this.tx = tx;
    }

    public ChangeReportEntity persistInCurrentTx(EntityManager em, String projectId, String jobId,
                                                 String baselineCommitSha, String workingTreeSnapshotId,
                                                 ChangeJobHandler.Candidate candidate) {
        Set<String> allSourceRefs = new LinkedHashSet<>();
        for (ChangeFactDto c : candidate.changes()) {
            allSourceRefs.addAll(c.sourceRefs());
        }
        for (ImpactDto i : candidate.impacts()) {
            allSourceRefs.addAll(i.sourceRefs());
        }
        for (SuggestionDto s : candidate.suggestedChecks()) {
            allSourceRefs.addAll(s.sourceRefs());
        }

        ChangeReportEntity entity = new ChangeReportEntity(
                candidate.reportId(),
                projectId,
                jobId,
                baselineCommitSha,
                workingTreeSnapshotId,
                DevCheckJson.toJson(candidate.changes()),
                DevCheckJson.toJson(candidate.impacts()),
                DevCheckJson.toJson(candidate.suggestedChecks()),
                DevCheckJson.toJson(allSourceRefs),
                candidate.modelName(),
                Instant.now(),
                candidate.suggestionStatus(),
                candidate.suggestionReason());
        em.persist(entity);
        return entity;
    }

    public Optional<ChangeReportDto> findById(String reportId) {
        return tx.inRequiredTx(em -> {
            ChangeReportEntity entity = em.find(ChangeReportEntity.class, reportId);
            if (entity == null) {
                return Optional.empty();
            }
            AnalysisJobEntity job = entity.getJobId() == null ? null
                    : em.find(AnalysisJobEntity.class, entity.getJobId());
            return Optional.of(toChangeReportDto(entity, job));
        });
    }

    public List<ChangeReportDto> findByFilters(String projectId,
                                               String baselineCommitShaOrNull,
                                               String workingTreeSnapshotIdOrNull) {
        return tx.inRequiredTx(em -> {
            ProjectRepository.requireProject(em, projectId, LockModeType.NONE);
            StringBuilder jpql = new StringBuilder(
                    "SELECT r, j FROM ChangeReportEntity r LEFT JOIN AnalysisJobEntity j "
                            + "ON j.id = r.jobId AND j.projectId = r.projectId WHERE r.projectId = :pid");
            if (baselineCommitShaOrNull != null) {
                jpql.append(" AND r.baselineCommitSha = :sha");
            }
            if (workingTreeSnapshotIdOrNull != null) {
                jpql.append(" AND r.workingTreeSnapshotId = :snap");
            }
            jpql.append(" ORDER BY r.createdAt ASC, r.id ASC");

            var query = em.createQuery(jpql.toString(), Object[].class)
                    .setParameter("pid", projectId);
            if (baselineCommitShaOrNull != null) {
                query.setParameter("sha", baselineCommitShaOrNull);
            }
            if (workingTreeSnapshotIdOrNull != null) {
                query.setParameter("snap", workingTreeSnapshotIdOrNull);
            }
            return query.getResultList().stream()
                    .map(row -> toChangeReportDto((ChangeReportEntity) row[0], (AnalysisJobEntity) row[1]))
                    .toList();
        });
    }

    public static ChangeReportDto toChangeReportDto(ChangeReportEntity entity, AnalysisJobEntity job) {
        ChangeJobDto request = job == null ? null
                : DevCheckJson.fromJson(job.getRequestPayloadJson(), ChangeJobDto.class);
        return new ChangeReportDto(
                entity.getId(),
                entity.getBaselineCommitSha(),
                entity.getWorkingTreeSnapshotId(),
                DevCheckJson.fromJson(entity.getChangesJson(), CHANGE_LIST_TYPE),
                DevCheckJson.fromJson(entity.getImpactsJson(), IMPACT_LIST_TYPE),
                DevCheckJson.fromJson(entity.getSuggestedChecksJson(), SUGGESTION_LIST_TYPE),
                request == null ? List.of() : request.sources(),
                request == null ? List.of() : request.criteria(),
                entity.getSuggestionStatus(),
                entity.getSuggestionReason());
    }
}
