package edu.devcheck.server;

import edu.devcheck.server.job.JobExecutionCoordinator;
import edu.devcheck.server.persistence.DataSourceProvider;
import edu.devcheck.server.persistence.SchemaMigrator;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.repository.AcceptanceReportRepository;
import edu.devcheck.server.repository.AnalysisJobRepository;
import edu.devcheck.server.repository.AuditEventRepository;
import edu.devcheck.server.repository.ChangeReportRepository;
import edu.devcheck.server.repository.ProjectRepository;
import edu.devcheck.server.repository.TestDraftRepository;
import edu.devcheck.server.repository.TestRunRepository;
import edu.devcheck.server.rest.HealthResource;
import edu.devcheck.server.rest.JobResource;
import edu.devcheck.server.rest.ProjectResource;
import edu.devcheck.server.spi.AnalysisHandlerRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.Persistence;
import org.h2.jdbcx.JdbcDataSource;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * In-process JPA + JDBC test harness executing the exact deploy/db/V1__init_schema.sql migration
 * against H2 in PostgreSQL compatibility mode with true REQUIRES_NEW short-transaction isolation.
 */
final class TestServerStack implements AutoCloseable {
    final String jdbcUrl;
    final DataSource dataSource;
    final DataSourceProvider dataSourceProvider;
    final SchemaMigrator schemaMigrator;
    final EntityManagerFactory emf;
    final ResourceLocalTxRunner txRunner;
    final AnalysisHandlerRegistry handlerRegistry;
    final AuditEventRepository auditEventRepository;
    final ProjectRepository projectRepository;
    final TestDraftRepository testDraftRepository;
    final ChangeReportRepository changeReportRepository;
    final AcceptanceReportRepository acceptanceReportRepository;
    final TestRunRepository testRunRepository;
    final AnalysisJobRepository analysisJobRepository;
    final JobExecutionCoordinator jobCoordinator;
    final HealthResource healthResource;
    final ProjectResource projectResource;
    final JobResource jobResource;

    private TestServerStack(String jdbcUrl, int maxConcurrency, long timeoutMs, int maxQueueSize) {
        this.jdbcUrl = jdbcUrl;
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL(jdbcUrl);
        h2.setUser("sa");
        h2.setPassword("");
        this.dataSource = h2;

        this.dataSourceProvider = new DataSourceProvider(h2);
        this.schemaMigrator = new SchemaMigrator(dataSourceProvider);
        if (!this.schemaMigrator.migrateIfNeeded()) {
            throw new IllegalStateException("Test schema migration failed");
        }

        Map<String, Object> props = new HashMap<>();
        props.put("jakarta.persistence.jdbc.driver", "org.h2.Driver");
        props.put("jakarta.persistence.jdbc.url", jdbcUrl);
        props.put("jakarta.persistence.jdbc.user", "sa");
        props.put("jakarta.persistence.jdbc.password", "");
        props.put("hibernate.hbm2ddl.auto", "validate");
        this.emf = Persistence.createEntityManagerFactory("devcheckTestPU", props);
        this.txRunner = new ResourceLocalTxRunner(emf);

        this.handlerRegistry = new AnalysisHandlerRegistry();
        this.handlerRegistry.initialize();

        this.auditEventRepository = new AuditEventRepository(txRunner);
        this.projectRepository = new ProjectRepository(txRunner);
        this.testDraftRepository = new TestDraftRepository(txRunner);
        this.changeReportRepository = new ChangeReportRepository(txRunner);
        this.acceptanceReportRepository = new AcceptanceReportRepository(txRunner);
        this.testRunRepository = new TestRunRepository(
                txRunner, acceptanceReportRepository, auditEventRepository, handlerRegistry);
        this.analysisJobRepository = new AnalysisJobRepository(
                txRunner, testDraftRepository, changeReportRepository, auditEventRepository);
        this.analysisJobRepository.failInterruptedInFlightJobsOnStartup();

        this.jobCoordinator = new JobExecutionCoordinator(
                analysisJobRepository, handlerRegistry, maxConcurrency, timeoutMs, maxQueueSize);
        this.jobCoordinator.start();

        this.healthResource = new HealthResource(schemaMigrator);
        this.projectResource = new ProjectResource(
                projectRepository, acceptanceReportRepository, changeReportRepository,
                testRunRepository, jobCoordinator);
        this.jobResource = new JobResource(jobCoordinator);
    }

    static TestServerStack create(String dbName) {
        return create(dbName, 2, 5_000L, 64);
    }

    static TestServerStack create(String dbName, int maxConcurrency, long timeoutMs, int maxQueueSize) {
        String url = "jdbc:h2:mem:" + dbName
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1";
        return new TestServerStack(url, maxConcurrency, timeoutMs, maxQueueSize);
    }

    static TestServerStack restartOnExistingUrl(String existingJdbcUrl, int maxConcurrency, long timeoutMs) {
        return new TestServerStack(existingJdbcUrl, maxConcurrency, timeoutMs, 64);
    }

    @Override
    public void close() {
        jobCoordinator.shutdown();
        if (emf.isOpen()) {
            emf.close();
        }
    }

    static final class ResourceLocalTxRunner implements TransactionRunner {
        private final EntityManagerFactory emf;
        private final ThreadLocal<EntityManager> activeEm = new ThreadLocal<>();

        ResourceLocalTxRunner(EntityManagerFactory emf) {
            this.emf = emf;
        }

        boolean isCurrentThreadInTransaction() {
            EntityManager em = activeEm.get();
            return em != null && em.getTransaction().isActive();
        }

        @Override
        public <T> T inRequiredTx(Function<EntityManager, T> work) {
            EntityManager existing = activeEm.get();
            if (existing != null && existing.getTransaction().isActive()) {
                return work.apply(existing);
            }
            return executeFreshTx(work);
        }

        @Override
        public <T> T inNewTx(Function<EntityManager, T> work) {
            EntityManager suspended = activeEm.get();
            activeEm.remove();
            try {
                return executeFreshTx(work);
            } finally {
                if (suspended != null) {
                    activeEm.set(suspended);
                } else {
                    activeEm.remove();
                }
            }
        }

        @Override
        public void runInRequiredTx(Consumer<EntityManager> work) {
            inRequiredTx(em -> {
                work.accept(em);
                return null;
            });
        }

        @Override
        public void runInNewTx(Consumer<EntityManager> work) {
            inNewTx(em -> {
                work.accept(em);
                return null;
            });
        }

        private <T> T executeFreshTx(Function<EntityManager, T> work) {
            EntityManager em = emf.createEntityManager();
            activeEm.set(em);
            EntityTransaction tx = em.getTransaction();
            try {
                tx.begin();
                T result = work.apply(em);
                if (tx.isActive()) {
                    if (tx.getRollbackOnly()) {
                        tx.rollback();
                    } else {
                        tx.commit();
                    }
                }
                return result;
            } catch (RuntimeException e) {
                if (tx.isActive()) {
                    try {
                        tx.rollback();
                    } catch (RuntimeException ignored) {
                        // preserve original exception
                    }
                }
                throw e;
            } finally {
                activeEm.remove();
                em.close();
            }
        }
    }
}
