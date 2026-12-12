package edu.devcheck.server.spi;

import edu.devcheck.contracts.AnalysisHandler;
import edu.devcheck.contracts.DevCheckStates.AcceptanceStatus;
import edu.devcheck.contracts.DevCheckStates.EvidenceReason;
import edu.devcheck.contracts.EvidenceExplanation;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ReportFileDto;
import edu.devcheck.server.dto.ApiDtos.SourceChunkDto;
import edu.devcheck.server.dto.ApiDtos.SuggestionDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.HashingAndSanitizer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Opt-in scripted test handlers enabled ONLY when -Ddevcheck.test.handlers=enabled
 * (or DEV_CHECK_TEST_HANDLERS=enabled). Never registered in default production startup.
 */
public final class ScriptedTestHandlers {
    public static final String HEADER_DELAY_MS = "X-DevCheck-Test-Delay-Ms";
    public static final String HEADER_BEHAVIOR = "X-DevCheck-Test-Behavior";
    public static final String HEADER_FAULT = "X-DevCheck-Test-Fault";
    public static final String HEADER_TIMEOUT_MS = "X-DevCheck-Test-Timeout-Ms";

    private static final Pattern DELAY_KEY_PATTERN = Pattern.compile("delay-(\\d+)ms", Pattern.CASE_INSENSITIVE);

    private ScriptedTestHandlers() {
    }

    public static DraftJobHandler createDraftHandler(JobFaultInjector faultInjector) {
        return request -> {
            DraftJobHandler.Input input = request.input();
            String idemKey = input.jobRequest().idempotencyKey();
            applyScriptedDirectives(request, idemKey, input.metadata(), faultInjector);

            List<String> refs = input.snapshot().chunks().isEmpty()
                    ? List.of()
                    : List.of(input.snapshot().chunks().get(0).sourceId());
            String safeClass = sanitizeIdentifier(input.criterion().acId()) + "DraftTest";
            String code = "package generated;\n\nimport org.junit.jupiter.api.Test;\n"
                    + "import static org.junit.jupiter.api.Assertions.assertTrue;\n\n"
                    + "class " + safeClass + " {\n"
                    + "    @Test\n"
                    + "    void verifies_" + sanitizeIdentifier(input.criterion().acId()) + "_rev"
                    + input.criterion().revision() + "() {\n"
                    + "        assertTrue(true);\n"
                    + "    }\n"
                    + "}\n";
            return new DraftJobHandler.Candidate(
                    null,
                    "src/test/java/generated/" + safeClass + ".java",
                    code,
                    HashingAndSanitizer.sha256Hex(code),
                    refs,
                    "scripted-test-handler",
                    "{\"mode\":\"TEST_HANDLER\"}");
        };
    }

    public static ChangeJobHandler createChangeHandler(JobFaultInjector faultInjector) {
        return request -> {
            ChangeJobHandler.Input input = request.input();
            String idemKey = input.jobRequest().idempotencyKey();
            applyScriptedDirectives(request, idemKey, input.metadata(), faultInjector);

            List<String> refs = input.jobRequest().sources().stream()
                    .map(SourceChunkDto::sourceId)
                    .limit(1)
                    .toList();
            List<SuggestionDto> suggestions = List.of(
                    new SuggestionDto(
                            "Verify impacted components against baseline " + input.jobRequest().baselineCommitSha(),
                            refs));
            return new ChangeJobHandler.Candidate(
                    null,
                    input.jobRequest().changes(),
                    input.jobRequest().impacts(),
                    suggestions,
                    "scripted-test-handler");
        };
    }

    public static RunEvaluationHandler createRunEvaluationHandler() {
        return input -> {
            TestRunDto run = input.testRun();
            List<RunEvaluationHandler.EvidenceRecord> evidences = new ArrayList<>();
            List<String> evidenceIds = new ArrayList<>();
            for (ReportFileDto reportFile : run.reports()) {
                String evId = HashingAndSanitizer.newId("evidence");
                evidences.add(new RunEvaluationHandler.EvidenceRecord(
                        evId,
                        reportFile.path(),
                        reportFile.sha256(),
                        null,
                        reportFile.xml(),
                        "RAW"));
                evidenceIds.add(evId);
            }

            boolean snapshotStable = run.sourceHashBefore().equals(run.sourceHashAfter())
                    && run.testHashBefore().equals(run.testHashAfter())
                    && !"SNAPSHOT_CHANGED".equals(run.runStatus());

            List<RunEvaluationHandler.EvaluatedReport> reports = new ArrayList<>();
            for (CriterionDto criterion : input.criteria()) {
                Optional<MappingDto> mapping = input.mappings().stream()
                        .filter(m -> m.acId().equals(criterion.acId()) && m.revision() == criterion.revision())
                        .findFirst();

                AcceptanceStatus status;
                List<String> reasons = new ArrayList<>();
                if (!snapshotStable) {
                    status = AcceptanceStatus.NEEDS_EVIDENCE;
                    reasons.add(EvidenceReason.SNAPSHOT_CHANGED.name());
                } else if (!run.complete() || !"FINISHED".equals(run.runStatus())) {
                    status = AcceptanceStatus.NEEDS_EVIDENCE;
                    reasons.add(EvidenceReason.INCOMPLETE_RUN.name());
                } else if (mapping.isEmpty() || mapping.get().requiredTestcaseKeys().isEmpty()) {
                    status = AcceptanceStatus.NEEDS_EVIDENCE;
                    reasons.add(EvidenceReason.NO_MAPPING.name());
                } else if (evidences.isEmpty()) {
                    status = AcceptanceStatus.NEEDS_EVIDENCE;
                    reasons.add(EvidenceReason.NO_REPORT.name());
                } else if (run.exitCode() == 0) {
                    status = AcceptanceStatus.VERIFIED;
                } else {
                    status = AcceptanceStatus.FAILED;
                    reasons.add(EvidenceReason.TEST_FAILED.name());
                }

                List<String> reportEvidences = status == AcceptanceStatus.NEEDS_EVIDENCE && evidences.isEmpty()
                        ? List.of()
                        : evidenceIds;
                String explanationText = "Deterministic evaluation for " + criterion.acId()
                        + "@rev" + criterion.revision() + ": " + status.name();
                String validationStatus = "DETERMINISTIC_FALLBACK";
                if (input.explanationProvider() != null) {
                    EvidenceExplanation.Explanation candidate = input.explanationProvider().explain(
                            new EvidenceExplanation.Facts(
                                    criterion.acId(),
                                    run.snapshotId(),
                                    run.runId(),
                                    status,
                                    reasons,
                                    reportEvidences));
                    if (candidate != null && candidate.text() != null && !candidate.text().isBlank()
                            && reportEvidences.containsAll(candidate.evidenceIds())) {
                        explanationText = candidate.text();
                        validationStatus = "VALIDATED_PROVIDER";
                    }
                }

                reports.add(new RunEvaluationHandler.EvaluatedReport(
                        criterion.acId(),
                        criterion.revision(),
                        status,
                        reasons,
                        reportEvidences,
                        explanationText,
                        validationStatus));
            }
            return new RunEvaluationHandler.Output(evidences, reports);
        };
    }

    private static void applyScriptedDirectives(AnalysisHandler.Request<?> request,
                                                String idempotencyKey,
                                                Map<String, String> metadata,
                                                JobFaultInjector faultInjector) throws InterruptedException {
        String keyLower = idempotencyKey == null ? "" : idempotencyKey.toLowerCase(Locale.ROOT);
        String behavior = metadata.getOrDefault(HEADER_BEHAVIOR, "").trim().toUpperCase(Locale.ROOT);
        String fault = metadata.getOrDefault(HEADER_FAULT, "").trim().toUpperCase(Locale.ROOT);

        long delayMs = 0L;
        String delayHeader = metadata.get(HEADER_DELAY_MS);
        if (delayHeader != null && !delayHeader.isBlank()) {
            try {
                delayMs = Math.max(0L, Long.parseLong(delayHeader.trim()));
            } catch (NumberFormatException ignored) {
                // ignore malformed test delay header
            }
        } else {
            Matcher m = DELAY_KEY_PATTERN.matcher(keyLower);
            if (m.find()) {
                delayMs = Long.parseLong(m.group(1));
            }
        }

        if ("TIMEOUT".equals(behavior) || keyLower.contains("timeout")) {
            long untilDeadlineMs = Math.max(200L, Duration.between(Instant.now(), request.deadline()).toMillis() + 1_000L);
            Thread.sleep(Math.min(untilDeadlineMs, 60_000L));
        } else if (delayMs > 0L) {
            Thread.sleep(Math.min(delayMs, 60_000L));
        }

        if ("FAIL".equals(behavior) || keyLower.contains("fail-handler")) {
            throw new DevCheckApiException(400, "INVALID_DRAFT", "Simulated handler failure for " + request.jobId());
        }

        if ("ROLLBACK_BEFORE_AUDIT".equals(behavior)
                || "ROLLBACK_BEFORE_AUDIT".equals(fault)
                || keyLower.contains("rollback-before-audit")) {
            faultInjector.armForJobId(request.jobId(), JobFaultInjector.Mode.FAIL_BEFORE_AUDIT);
        } else if ("ROLLBACK".equals(behavior)
                || "ROLLBACK_AFTER_AUDIT".equals(behavior)
                || "ROLLBACK".equals(fault)
                || "ROLLBACK_AFTER_AUDIT".equals(fault)
                || keyLower.contains("rollback")) {
            faultInjector.armForJobId(request.jobId(), JobFaultInjector.Mode.FAIL_AFTER_AUDIT);
        }
    }

    private static String sanitizeIdentifier(String raw) {
        String cleaned = raw.replaceAll("[^A-Za-z0-9_]", "_");
        if (cleaned.isEmpty() || Character.isDigit(cleaned.charAt(0))) {
            return "Ac_" + cleaned;
        }
        return cleaned;
    }
}
