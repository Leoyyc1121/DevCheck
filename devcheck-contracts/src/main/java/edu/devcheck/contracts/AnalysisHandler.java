package edu.devcheck.contracts;

import java.time.Instant;

/**
 * Server-side port between the shared job scheduler and a product handler.
 * The scheduler owns job state and persistence; the handler returns a candidate result.
 */
@FunctionalInterface
public interface AnalysisHandler<I, O> {
    O analyze(Request<I> request) throws Exception;

    record Request<I>(String projectId, String jobId, Instant deadline, I input) {
    }
}
