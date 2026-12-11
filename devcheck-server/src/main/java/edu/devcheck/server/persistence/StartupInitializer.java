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
        boolean migrated = schemaMigrator.migrateIfNeeded();
        if (migrated) {
            try {
                int recovered = analysisJobRepository.failInterruptedInFlightJobsOnStartup();
                if (recovered > 0) {
                    LOG.log(Level.INFO, "Marked {0} interrupted in-flight jobs as FAILED on startup", recovered);
                }
            } catch (Exception e) {
                LOG.log(Level.WARNING, "In-flight job startup recovery skipped: {0}",
                        HashingAndSanitizer.sanitizeText(e.getMessage()));
            }
        }
    }
}
