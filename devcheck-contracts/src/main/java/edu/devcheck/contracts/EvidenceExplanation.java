package edu.devcheck.contracts;

import java.util.List;

import static edu.devcheck.contracts.DevCheckStates.AcceptanceStatus;

/** Its result may supply explanatory text, while the caller retains the given status. */
@FunctionalInterface
public interface EvidenceExplanation {
    Explanation explain(Facts facts);

    /** Network providers also honor the shared cutoff for the entire run. */
    default Explanation explain(Facts facts, java.time.Instant deadline) {
        return java.time.Instant.now().isBefore(deadline) ? explain(facts) : null;
    }

    /** A single unambiguous XML match. Never include XML, arguments, logs or stack traces. */
    record Observation(String method, String outcome, String diagnostic) {}

    record Facts(String acId, String snapshotId, String runId, AcceptanceStatus status,
                 List<String> reasonCodes, List<String> evidenceIds,
                 String requirement, List<Observation> observations) {
        public Facts(String acId, String snapshotId, String runId, AcceptanceStatus status,
                     List<String> reasonCodes, List<String> evidenceIds) {
            this(acId, snapshotId, runId, status, reasonCodes, evidenceIds, "", List.of());
        }
        public Facts {
            observations = List.copyOf(observations);
            reasonCodes = List.copyOf(reasonCodes);
            evidenceIds = List.copyOf(evidenceIds);
        }
    }

    record Explanation(String text, List<String> evidenceIds) {
        public Explanation {
            evidenceIds = List.copyOf(evidenceIds);
        }
    }
}
