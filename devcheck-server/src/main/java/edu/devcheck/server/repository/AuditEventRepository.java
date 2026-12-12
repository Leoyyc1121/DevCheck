package edu.devcheck.server.repository;

import edu.devcheck.server.entity.AuditEventEntity;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.List;

/**
 * Public repository port for immutable, sanitized {@link AuditEventEntity} records.
 */
@ApplicationScoped
public class AuditEventRepository {
    private TransactionRunner tx;

    protected AuditEventRepository() {
    }

    @Inject
    public AuditEventRepository(TransactionRunner tx) {
        this.tx = tx;
    }

    /**
     * Persists a sanitized AuditEvent inside an existing active transaction so it commits or rolls back
     * atomically with the corresponding domain result.
     */
    public AuditEventEntity persistInCurrentTx(EntityManager em, String projectId, String jobId,
                                               String action, String rawOutcome) {
        AuditEventEntity event = new AuditEventEntity(
                HashingAndSanitizer.newId("audit"),
                projectId,
                jobId,
                action,
                HashingAndSanitizer.sanitizeText(rawOutcome),
                Instant.now());
        em.persist(event);
        return event;
    }

    public List<AuditEventEntity> findByProject(String projectId) {
        return tx.inRequiredTx(em -> em.createQuery(
                        "SELECT a FROM AuditEventEntity a WHERE a.projectId = :pid ORDER BY a.createdAt ASC, a.id ASC",
                        AuditEventEntity.class)
                .setParameter("pid", projectId)
                .getResultList());
    }

    public List<AuditEventEntity> findByJobId(String jobId) {
        return tx.inRequiredTx(em -> em.createQuery(
                        "SELECT a FROM AuditEventEntity a WHERE a.jobId = :jid ORDER BY a.createdAt ASC, a.id ASC",
                        AuditEventEntity.class)
                .setParameter("jid", jobId)
                .getResultList());
    }
}
