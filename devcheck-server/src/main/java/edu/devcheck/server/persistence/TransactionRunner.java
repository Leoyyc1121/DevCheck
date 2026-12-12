package edu.devcheck.server.persistence;

import jakarta.persistence.EntityManager;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Short-transaction boundary abstraction supporting container JTA transactions on WildFly
 * and resource-local JPA transactions in standalone JUnit component tests.
 */
public interface TransactionRunner {
    <T> T inRequiredTx(Function<EntityManager, T> work);

    <T> T inNewTx(Function<EntityManager, T> work);

    void runInRequiredTx(Consumer<EntityManager> work);

    void runInNewTx(Consumer<EntityManager> work);
}
