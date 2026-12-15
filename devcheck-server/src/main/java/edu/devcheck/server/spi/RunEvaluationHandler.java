package edu.devcheck.server.spi;

import edu.devcheck.contracts.DevCheckStates.AcceptanceStatus;
import edu.devcheck.contracts.EvidenceExplanation.Observation;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.support.HashingAndSanitizer;

import java.util.List;
import java.util.Objects;

/**
 * Public SPI port for M2 (DEV-005) deterministic Surefire report parsing and acceptance evaluation.
 */
@FunctionalInterface
public interface RunEvaluationHandler {
    Output evaluate(Input input) throws Exception;

    record Input(
            ProjectDto project,
            SnapshotDto snapshot,
            List<CriterionDto> criteria,
            List<MappingDto> mappings,
            TestRunDto testRun) {
        public Input {
            criteria = criteria == null ? List.of() : List.copyOf(criteria);
            mappings = mappings == null ? List.of() : List.copyOf(mappings);
        }
    }

    record EvidenceRecord(
            String evidenceId,
            String relativeReportPath,
            String reportHash,
            String testcaseKey,
            String rawXml,
            String parseStatus) {
        public EvidenceRecord {
            if (evidenceId == null || evidenceId.isBlank()) {
                evidenceId = HashingAndSanitizer.newId("evidence");
            }
            Objects.requireNonNull(relativeReportPath, "relativeReportPath");
            Objects.requireNonNull(reportHash, "reportHash");
            Objects.requireNonNull(rawXml, "rawXml");
            if (parseStatus == null || parseStatus.isBlank()) {
                parseStatus = "RAW";
            }
        }
    }

    record EvaluatedReport(
            String acId,
            int revision,
            AcceptanceStatus status,
            List<String> reasonCodes,
            List<String> evidenceIds,
            String explanation,
            String explanationValidationStatus,
            List<Observation> observations) {
        public EvaluatedReport(String acId, int revision, AcceptanceStatus status, List<String> reasonCodes,
                               List<String> evidenceIds, String explanation, String validationStatus) {
            this(acId, revision, status, reasonCodes, evidenceIds, explanation, validationStatus, List.of());
        }

        public EvaluatedReport {
            observations = List.copyOf(observations);
            Objects.requireNonNull(acId, "acId");
            Objects.requireNonNull(status, "status");
            reasonCodes = reasonCodes == null ? List.of() : List.copyOf(reasonCodes);
            evidenceIds = evidenceIds == null ? List.of() : List.copyOf(evidenceIds);
            if (explanation == null || explanation.isBlank()) {
                explanation = "Deterministic status: " + status.name();
            }
            if (explanationValidationStatus == null || explanationValidationStatus.isBlank()) {
                explanationValidationStatus = "DETERMINISTIC_FALLBACK";
            }
        }
    }

    record Output(List<EvidenceRecord> evidences, List<EvaluatedReport> reports) {
        public Output {
            evidences = evidences == null ? List.of() : List.copyOf(evidences);
            reports = reports == null ? List.of() : List.copyOf(reports);
        }
    }
}
