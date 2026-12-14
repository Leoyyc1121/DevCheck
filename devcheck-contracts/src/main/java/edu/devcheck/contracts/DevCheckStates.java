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
        SNAPSHOT_CHANGED, MISSING_TEST, INCOMPLETE_RUN, TEST_FAILED, RUN_TIMEOUT, DUPLICATE_KEY
    }

    public enum SourceSide {
        BASELINE, WORKTREE
    }

    public enum ChangeType {
        ADDED, MODIFIED, DELETED, RENAMED, SKIPPED, NO_NET_CHANGE
    }

    public enum ChangeLayer {
        COMMITTED, STAGED, UNSTAGED, UNTRACKED
    }

    public enum SkipReason {
        BINARY, OVERSIZE, EXCLUDED, SYMLINK, UNREADABLE
    }

    public enum SuggestionStatus {
        AVAILABLE, UNAVAILABLE, NOT_REQUESTED
    }
}
