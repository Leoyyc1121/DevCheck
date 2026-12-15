package edu.devcheck.server.spi;

import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.core.EvidenceEngine;
import edu.devcheck.core.SurefireParser;
import edu.devcheck.server.dto.ApiDtos.ReportFileDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.support.DevCheckApiException;

import java.util.List;

/**
 * Production adapter (DEV-005): binds the server-side {@link RunEvaluationHandler} port to the
 * deterministic {@link EvidenceEngine} in devcheck-core. Rejected uploads surface as 400
 * INVALID_INPUT and never reach persistence; accepted runs are evaluated without any model input.
 */
public final class CoreRunEvaluationAdapter implements RunEvaluationHandler {
    private final EvidenceEngine engine;

    public CoreRunEvaluationAdapter() {
        this(new EvidenceEngine());
    }

    public CoreRunEvaluationAdapter(EvidenceEngine engine) {
        this.engine = engine;
    }

    @Override
    public Output evaluate(Input input) {
        TestRunDto run = input.testRun();
        var manifest = new java.util.LinkedHashMap<String, String>();
        input.snapshot().manifest().forEach(file -> manifest.put(file.path(), file.sha256()));
        if (!input.snapshot().snapshotId().equals(run.snapshotId())
                || !ContentHashes.manifest(manifest).equals(run.sourceHashBefore())) {
            throw DevCheckApiException.snapshotConflict("Reviewed source manifest does not match the run");
        }
        List<EvidenceEngine.CriterionRef> criteria = run.criteria().stream()
                .map(ref -> new EvidenceEngine.CriterionRef(ref.acId(), ref.revision()))
                .toList();
        List<EvidenceEngine.MappingRef> mappings = input.mappings().stream()
                .map(m -> new EvidenceEngine.MappingRef(
                        m.acId(), m.revision(), m.requiredTestcaseKeys(), m.mappingVersion()))
                .toList();
        List<EvidenceEngine.ReportFile> reports = run.reports().stream()
                .map(CoreRunEvaluationAdapter::toCoreReport)
                .toList();
        EvidenceEngine.RunInfo runInfo = new EvidenceEngine.RunInfo(
                run.runId(), run.snapshotId(), run.testSuiteHash(),
                run.sourceHashBefore(), run.sourceHashAfter(),
                run.testHashBefore(), run.testHashAfter(),
                run.complete(), run.exitCode(), run.runStatus(),
                run.startedAt(), run.endedAt());

        EvidenceEngine.Result result;
        try {
            result = engine.evaluate(new EvidenceEngine.Input(runInfo, criteria, mappings, reports));
        } catch (SurefireParser.ReportRejectedException rejected) {
            throw DevCheckApiException.invalidInput(
                    rejected.code() + ": " + rejected.getMessage());
        }

        List<EvidenceRecord> evidences = result.evidence().stream()
                .map(evidence -> new EvidenceRecord(
                        evidence.evidenceId(), evidence.path(), evidence.reportHash(),
                        evidence.testcaseKey(), evidence.rawXml(), evidence.parseStatus()))
                .toList();
        List<EvaluatedReport> evaluated = result.criteria().stream()
                .map(criterion -> new EvaluatedReport(
                        criterion.acId(), criterion.revision(), criterion.status(),
                        criterion.reasonCodes(), criterion.evidenceIds(),
                        criterion.explanation(), null, criterion.observations()))
                .toList();
        return new Output(evidences, evaluated);
    }

    private static EvidenceEngine.ReportFile toCoreReport(ReportFileDto report) {
        return new EvidenceEngine.ReportFile(report.path(), report.sha256(), report.xml());
    }
}
