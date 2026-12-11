package edu.devcheck.contracts;

/** Shared wire states, available independently of the server and desktop modules. */
public final class DevCheckStates {
    private DevCheckStates() {
    }

    public enum AcceptanceStatus {
        VERIFIED, FAILED, NEEDS_EVIDENCE
    }

    public enum JobStatus {
        QUEUED, RUNNING, SUCCEEDED, FAILED, TIMEOUT
    }

    public enum DraftStatus {
        REVIEW_REQUIRED, APPROVED, REJECTED
    }

    public enum EvidenceReason {
        SKIPPED, NO_REPORT, NO_MAPPING, STALE, COMPILE_FAILED,
        SNAPSHOT_CHANGED, MISSING_TEST, INCOMPLETE_RUN, TEST_FAILED, RUN_TIMEOUT
    }
}
