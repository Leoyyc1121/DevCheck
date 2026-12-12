package edu.devcheck.server.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import edu.devcheck.contracts.DevCheckStates.DraftStatus;
import edu.devcheck.server.dto.ApiDtos.DraftDto;
import edu.devcheck.server.entity.TestDraftEntity;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.spi.DraftJobHandler;
import edu.devcheck.server.support.DevCheckJson;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Public repository port for {@link TestDraftEntity} records (always saved initially as REVIEW_REQUIRED).
 */
@ApplicationScoped
public class TestDraftRepository {
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private TransactionRunner tx;

    protected TestDraftRepository() {
    }

    @Inject
    public TestDraftRepository(TransactionRunner tx) {
        this.tx = tx;
    }

    public TestDraftEntity persistInCurrentTx(EntityManager em, String projectId, String jobId,
                                              String snapshotId, String acId, int acRevision,
                                              DraftJobHandler.Candidate candidate) {
        TestDraftEntity entity = new TestDraftEntity(
                candidate.draftId(),
                projectId,
                jobId,
                snapshotId,
                acId,
                acRevision,
                DraftStatus.REVIEW_REQUIRED.name(),
                candidate.relativeTestPath(),
                candidate.code(),
                candidate.draftHash(),
                DevCheckJson.toJson(candidate.sourceRefs()),
                candidate.modelName(),
                candidate.provenanceJson(),
                Instant.now());
        em.persist(entity);
        return entity;
    }

    public Optional<DraftDto> findById(String draftId) {
        return tx.inRequiredTx(em -> {
            TestDraftEntity entity = em.find(TestDraftEntity.class, draftId);
            return entity == null ? Optional.empty() : Optional.of(toDraftDto(entity));
        });
    }

    public List<DraftDto> findByProject(String projectId) {
        return tx.inRequiredTx(em -> {
            ProjectRepository.requireProject(em, projectId, LockModeType.NONE);
            return em.createQuery(
                        "SELECT d FROM TestDraftEntity d WHERE d.projectId = :pid ORDER BY d.createdAt ASC, d.id ASC",
                        TestDraftEntity.class)
                .setParameter("pid", projectId)
                .getResultList()
                .stream()
                .map(TestDraftRepository::toDraftDto)
                .toList();
        });
    }

    public static DraftDto toDraftDto(TestDraftEntity entity) {
        return new DraftDto(
                entity.getId(),
                entity.getSnapshotId(),
                entity.getAcId(),
                entity.getAcRevision(),
                entity.getStatus(),
                entity.getRelativeTestPath(),
                entity.getCode(),
                entity.getDraftHash(),
                DevCheckJson.fromJson(entity.getSourceRefsJson(), STRING_LIST_TYPE));
    }
}
