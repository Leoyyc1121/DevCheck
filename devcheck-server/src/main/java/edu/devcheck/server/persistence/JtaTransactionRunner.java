package edu.devcheck.server.persistence;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.transaction.Transactional;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Container-managed Jakarta Transactions (JTA) implementation of {@link TransactionRunner}.
 * Every public method carries an explicit {@link Transactional} boundary so CDI proxy interception always applies.
 */
@ApplicationScoped
public class JtaTransactionRunner implements TransactionRunner {
    @PersistenceContext(unitName = "devcheckPU")
    private EntityManager entityManager;

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public <T> T inRequiredTx(Function<EntityManager, T> work) {
        return work.apply(entityManager);
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public <T> T inNewTx(Function<EntityManager, T> work) {
        return work.apply(entityManager);
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public void runInRequiredTx(Consumer<EntityManager> work) {
        work.accept(entityManager);
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void runInNewTx(Consumer<EntityManager> work) {
        work.accept(entityManager);
    }
}
