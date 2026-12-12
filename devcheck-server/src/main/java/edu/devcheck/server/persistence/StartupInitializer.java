package edu.devcheck.server.persistence;

import edu.devcheck.server.job.JobExecutionCoordinator;
import edu.devcheck.server.repository.AnalysisJobRepository;
import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Eagerly executes idempotent SQL schema migration and recovers any interrupted in-flight jobs
 * when the Jakarta EE WAR application context initializes.
 */
@ApplicationScoped
public class StartupInitializer {
    private static final Logger LOG = Logger.getLogger(StartupInitializer.class.getName());

    private boolean initialized;
    private SchemaMigrator schemaMigrator;
    private AnalysisJobRepository analysisJobRepository;
    private JobExecutionCoordinator jobExecutionCoordinator;

    protected StartupInitializer() {
    }

    @Inject
    public StartupInitializer(SchemaMigrator schemaMigrator,
                              AnalysisJobRepository analysisJobRepository,
                              JobExecutionCoordinator jobExecutionCoordinator) {
        this.schemaMigrator = schemaMigrator;
        this.analysisJobRepository = analysisJobRepository;
        this.jobExecutionCoordinator = jobExecutionCoordinator;
    }

    public void onStartup(@Observes @Initialized(ApplicationScoped.class) Object event) {
        jobExecutionCoordinator.start();
        initializeStorage();
    }

    // Shared by startup, readiness probes and job submission. Retry until both steps succeed.
    public synchronized boolean initializeStorage() {
        if (initialized) {
            return true;
        }
        if (!schemaMigrator.migrateIfNeeded()) {
            return false;
        }
        try {
            int recovered = analysisJobRepository.failInterruptedInFlightJobsOnStartup();
            if (recovered > 0) {
                LOG.log(Level.INFO, "Marked {0} interrupted in-flight jobs as FAILED on startup", recovered);
            }
            initialized = true;
            return true;
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Pending job recovery failed: {0}",
                    HashingAndSanitizer.sanitizeText(e.getMessage()));
            return false;
        }
    }
}
