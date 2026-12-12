package edu.devcheck.server.spi;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fault-injection seam for verifying AC-19 atomic short-transaction rollback of job results and AuditEvents.
 */
public final class JobFaultInjector {
    public enum Mode {
        NONE,
        FAIL_BEFORE_AUDIT,
        FAIL_AFTER_AUDIT
    }

    public static final class FaultInjectedRollbackException extends RuntimeException {
        public FaultInjectedRollbackException(String message) {
            super(message);
        }
    }

    private final Map<String, Mode> modeByIdempotencyKey = new ConcurrentHashMap<>();
    private final Map<String, Mode> modeByJobId = new ConcurrentHashMap<>();
    private volatile Mode globalMode = Mode.NONE;

    public void armForIdempotencyKey(String idempotencyKey, Mode mode) {
        if (mode == null || mode == Mode.NONE) {
            modeByIdempotencyKey.remove(idempotencyKey);
        } else {
            modeByIdempotencyKey.put(idempotencyKey, mode);
        }
    }

    public void armForJobId(String jobId, Mode mode) {
        if (mode == null || mode == Mode.NONE) {
            modeByJobId.remove(jobId);
        } else {
            modeByJobId.put(jobId, mode);
        }
    }

    public void setGlobalMode(Mode mode) {
        this.globalMode = mode == null ? Mode.NONE : mode;
    }

    public void reset() {
        modeByIdempotencyKey.clear();
        modeByJobId.clear();
        globalMode = Mode.NONE;
    }

    public Mode resolveMode(String jobId, String idempotencyKey) {
        if (jobId != null) {
            Mode byJob = modeByJobId.get(jobId);
            if (byJob != null && byJob != Mode.NONE) {
                return byJob;
            }
        }
        if (idempotencyKey != null) {
            Mode byKey = modeByIdempotencyKey.get(idempotencyKey);
            if (byKey != null && byKey != Mode.NONE) {
                return byKey;
            }
        }
        return globalMode;
    }

    public void checkBeforeAudit(String jobId, String idempotencyKey) {
        if (resolveMode(jobId, idempotencyKey) == Mode.FAIL_BEFORE_AUDIT) {
            throw new FaultInjectedRollbackException(
                    "Injected persistence failure after result flush and before AuditEvent insert for job " + jobId);
        }
    }

    public void checkAfterAudit(String jobId, String idempotencyKey) {
        if (resolveMode(jobId, idempotencyKey) == Mode.FAIL_AFTER_AUDIT) {
            throw new FaultInjectedRollbackException(
                    "Injected persistence failure after result and AuditEvent flush for job " + jobId);
        }
    }
}
