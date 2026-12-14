package edu.devcheck.core;

import edu.devcheck.contracts.DevCheckStates.AcceptanceStatus;
import edu.devcheck.contracts.DevCheckStates.EvidenceReason;
import edu.devcheck.core.SurefireParser.Outcome;
import edu.devcheck.core.SurefireParser.ParsedReport;
import edu.devcheck.core.SurefireParser.TestCase;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Deterministic acceptance-evidence engine (DEV-005).
 *
 * <p>Implements the evaluation order frozen in design.md "验收判定顺序": the run integrity gate
 * first, then per-AC mapping-driven evaluation with exact testcase keys, then the three-way
 * VERIFIED / FAILED / NEEDS_EVIDENCE verdict. The engine never consults a model, never reads the
 * clock, and never lets an unmapped failure change a mapped AC.
 */
public final class EvidenceEngine {
    /** Timestamp tolerance when deciding whether an uploaded report belongs to this run. */
    public static final Duration STALE_TOLERANCE = Duration.ofSeconds(1);

    public record CriterionRef(String acId, int revision) {
        public CriterionRef {
            Objects.requireNonNull(acId, "acId");
        }
    }

    public record MappingRef(String acId, int revision, List<String> requiredTestcaseKeys,
                             Integer mappingVersion) {
        public MappingRef {
            Objects.requireNonNull(acId, "acId");
            requiredTestcaseKeys = requiredTestcaseKeys == null ? List.of()
                    : List.copyOf(requiredTestcaseKeys);
        }
    }

    public record ReportFile(String path, String sha256, String xml) {
        public ReportFile {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(xml, "xml");
        }
    }

    public record RunInfo(String runId, String snapshotId, String testSuiteHash,
                          String sourceHashBefore, String sourceHashAfter,
                          String testHashBefore, String testHashAfter,
                          boolean complete, int exitCode, String runStatus,
                          Instant startedAt, Instant endedAt) {
    }

    public record Input(RunInfo run, List<CriterionRef> criteria, List<MappingRef> mappings,
                        List<ReportFile> reports) {
        public Input {
            Objects.requireNonNull(run, "run");
            criteria = criteria == null ? List.of() : List.copyOf(criteria);
            mappings = mappings == null ? List.of() : List.copyOf(mappings);
            reports = reports == null ? List.of() : List.copyOf(reports);
        }
    }

    /** One persisted evidence row; testcaseKey is null for report-level rows. */
    public record EvidenceItem(String evidenceId, String path, String reportHash,
                               String testcaseKey, String rawXml, String parseStatus) {
    }

    public record EvaluatedCriterion(String acId, int revision, AcceptanceStatus status,
                                     List<String> reasonCodes, List<String> evidenceIds,
                                     String explanation) {
        public EvaluatedCriterion {
            reasonCodes = List.copyOf(reasonCodes);
            evidenceIds = List.copyOf(evidenceIds);
        }
    }

    public record Result(List<EvidenceItem> evidence, List<EvaluatedCriterion> criteria) {
        public Result {
            evidence = List.copyOf(evidence);
            criteria = List.copyOf(criteria);
        }
    }

    private record Hit(Outcome outcome, String evidenceId) {
    }

    private final SurefireParser parser;

    public EvidenceEngine() {
        this(new SurefireParser());
    }

    public EvidenceEngine(SurefireParser parser) {
        this.parser = Objects.requireNonNull(parser, "parser");
    }

    public Result evaluate(Input input) {
        RunInfo run = input.run();

        // Step: validate and parse every uploaded report. Malformed or hash-mismatched uploads are
        // rejected here (the adapter maps this to HTTP 400) and never become evidence.
        List<EvidenceItem> evidence = new ArrayList<>();
        List<String> allReportEvidenceIds = new ArrayList<>();
        Map<String, List<Hit>> hitsByKey = new LinkedHashMap<>();
        Map<String, List<String>> staleFileIdsByKey = new HashMap<>();
        var paths = new java.util.HashSet<String>();
        for (ReportFile report : input.reports()) {
            ParsedReport parsed = parser.parse(report.path(), report.sha256(), report.xml());
            if (!paths.add(parsed.path())) {
                throw new SurefireParser.ReportRejectedException("REPORT_INVALID", "Duplicate report path");
            }
            String fileEvidenceId = newEvidenceId();
            boolean stale = isStale(parsed, run);
            allReportEvidenceIds.add(fileEvidenceId);
            evidence.add(new EvidenceItem(fileEvidenceId, parsed.path(), parsed.reportHash(), null,
                    report.xml(), stale ? "STALE" : parsed.testCases().isEmpty() ? "EMPTY" : "PARSED"));
            if (stale) {
                for (TestCase testCase : parsed.testCases()) {
                    staleFileIdsByKey.computeIfAbsent(testCase.key(), key -> new ArrayList<>())
                            .add(fileEvidenceId);
                }
                continue;
            }
            for (TestCase testCase : parsed.testCases()) {
                String evidenceId = newEvidenceId();
                evidence.add(new EvidenceItem(evidenceId, parsed.path(), parsed.reportHash(),
                        testCase.key(), testCase.rawElement(), "PARSED"));
                hitsByKey.computeIfAbsent(testCase.key(), key -> new ArrayList<>())
                        .add(new Hit(testCase.outcome(), evidenceId));
            }
        }

        List<String> runIssues = runIssues(run, !hitsByKey.isEmpty() || !staleFileIdsByKey.isEmpty());

        List<EvaluatedCriterion> evaluated = new ArrayList<>();
        for (CriterionRef criterion : input.criteria()) {
            Optional<MappingRef> mapping = input.mappings().stream()
                    .filter(m -> m.acId().equals(criterion.acId()) && m.revision() == criterion.revision())
                    .findFirst();
            evaluated.add(evaluateCriterion(criterion, mapping, run, runIssues,
                    hitsByKey, staleFileIdsByKey, allReportEvidenceIds));
        }
        return new Result(evidence, evaluated);
    }

    private EvaluatedCriterion evaluateCriterion(CriterionRef criterion,
                                                 Optional<MappingRef> mapping,
                                                 RunInfo run,
                                                 List<String> runIssues,
                                                 Map<String, List<Hit>> hitsByKey,
                                                 Map<String, List<String>> staleFileIdsByKey,
                                                 List<String> allReportEvidenceIds) {
        LinkedHashSet<String> reasons = new LinkedHashSet<>(runIssues);
        LinkedHashSet<String> evidenceIds = new LinkedHashSet<>();
        AcceptanceStatus status;

        if (!runIssues.isEmpty()) {
            // Step 2: an invalid/incomplete run never yields FAILED from residual XML failures.
            status = AcceptanceStatus.NEEDS_EVIDENCE;
            evidenceIds.addAll(allReportEvidenceIds);
        } else if (mapping.isEmpty() || mapping.get().requiredTestcaseKeys().isEmpty()) {
            status = AcceptanceStatus.NEEDS_EVIDENCE;
            reasons.add(EvidenceReason.NO_MAPPING.name());
        } else {
            boolean anyFailure = false;
            boolean anyIssue = false;
            for (String key : new LinkedHashSet<>(mapping.get().requiredTestcaseKeys())) {
                List<Hit> hits = hitsByKey.getOrDefault(key, List.of());
                if (hits.isEmpty()) {
                    List<String> staleIds = staleFileIdsByKey.get(key);
                    if (staleIds != null && !staleIds.isEmpty()) {
                        reasons.add(EvidenceReason.STALE.name());
                        evidenceIds.addAll(staleIds);
                    } else {
                        reasons.add(EvidenceReason.MISSING_TEST.name());
                    }
                    anyIssue = true;
                } else if (hits.size() > 1) {
                    // Step 4: duplicate keys are ambiguous; even pass+failure cannot pick a winner.
                    reasons.add(EvidenceReason.DUPLICATE_KEY.name());
                    hits.forEach(hit -> evidenceIds.add(hit.evidenceId()));
                    anyIssue = true;
                } else {
                    Hit hit = hits.get(0);
                    evidenceIds.add(hit.evidenceId());
                    if (hit.outcome() == Outcome.FAILURE || hit.outcome() == Outcome.ERROR) {
                        anyFailure = true;
                    } else if (hit.outcome() == Outcome.SKIPPED) {
                        reasons.add(EvidenceReason.SKIPPED.name());
                        anyIssue = true;
                    }
                }
            }
            if (anyFailure) {
                status = AcceptanceStatus.FAILED;
                LinkedHashSet<String> ordered = new LinkedHashSet<>();
                ordered.add(EvidenceReason.TEST_FAILED.name());
                ordered.addAll(reasons);
                reasons = ordered;
            } else if (anyIssue) {
                status = AcceptanceStatus.NEEDS_EVIDENCE;
            } else {
                status = AcceptanceStatus.VERIFIED;
            }
        }

        String explanation = explanation(criterion, mapping.map(MappingRef::mappingVersion).orElse(null),
                status, reasons, run);
        return new EvaluatedCriterion(criterion.acId(), criterion.revision(), status,
                List.copyOf(reasons), List.copyOf(evidenceIds), explanation);
    }

    private static List<String> runIssues(RunInfo run, boolean hasReports) {
        LinkedHashSet<String> issues = new LinkedHashSet<>();
        if (!Objects.equals(run.sourceHashBefore(), run.sourceHashAfter())
                || !Objects.equals(run.testSuiteHash(), run.testHashBefore())
                || !Objects.equals(run.testHashBefore(), run.testHashAfter())) {
            issues.add(EvidenceReason.SNAPSHOT_CHANGED.name());
        }
        String status = run.runStatus() == null ? "" : run.runStatus();
        switch (status) {
            case "FINISHED" -> {
                if (!run.complete()) {
                    issues.add(EvidenceReason.INCOMPLETE_RUN.name());
                }
            }
            case "COMPILE_FAILED" -> issues.add(EvidenceReason.COMPILE_FAILED.name());
            case "TIMEOUT" -> issues.add(EvidenceReason.RUN_TIMEOUT.name());
            case "SNAPSHOT_CHANGED" -> issues.add(EvidenceReason.SNAPSHOT_CHANGED.name());
            default -> issues.add(EvidenceReason.INCOMPLETE_RUN.name());
        }
        if (!hasReports) {
            issues.add(EvidenceReason.NO_REPORT.name());
        }
        return List.copyOf(issues);
    }

    private static boolean isStale(ParsedReport parsed, RunInfo run) {
        if (run.startedAt() == null || parsed.suiteTimestamp() == null) {
            return false;
        }
        Instant earliest = run.startedAt().minus(STALE_TOLERANCE);
        if (parsed.suiteTimestamp().isBefore(earliest)) {
            return true;
        }
        return run.endedAt() != null
                && parsed.latestSuiteTimestamp().isAfter(run.endedAt().plus(STALE_TOLERANCE));
    }

    private static String explanation(CriterionRef criterion, Integer mappingVersion,
                                      AcceptanceStatus status, Collection<String> reasons, RunInfo run) {
        StringBuilder text = new StringBuilder("确定性判定 ").append(status.name()).append("：")
                .append(criterion.acId()).append(" r").append(criterion.revision())
                .append(mappingVersion == null ? "（无人工映射）" : "（映射 v" + mappingVersion + "）");
        switch (status) {
            case VERIFIED -> text.append("，必需测试全部唯一通过");
            case FAILED -> text.append("，存在失败或错误的必需测试");
            case NEEDS_EVIDENCE -> text.append("，不能作为当前通过证据");
        }
        if (!reasons.isEmpty()) {
            text.append("，原因 ").append(String.join(", ", reasons));
        }
        return text.append("；run ").append(run.runId())
                .append("，快照 ").append(run.snapshotId()).append("。").toString();
    }

    private static String newEvidenceId() {
        return "evidence-" + UUID.randomUUID();
    }
}
