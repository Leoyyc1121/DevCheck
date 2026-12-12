package edu.devcheck.server.spi;

import edu.devcheck.contracts.AnalysisHandler;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.DraftJobDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.support.HashingAndSanitizer;

import java.util.List;
import java.util.Map;

/**
 * Public SPI port for M2 (DEV-004) test draft generation handlers.
 */
@FunctionalInterface
public interface DraftJobHandler extends AnalysisHandler<DraftJobHandler.Input, DraftJobHandler.Candidate> {

    record Input(
            ProjectDto project,
            CriterionDto criterion,
            SnapshotDto snapshot,
            DraftJobDto jobRequest,
            Map<String, String> metadata) {
        public Input {
            metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }
    }

    record Candidate(
            String draftId,
            String relativeTestPath,
            String code,
            String draftHash,
            List<String> sourceRefs,
            String modelName,
            String provenanceJson) {
        public Candidate {
            if (draftId == null || draftId.isBlank()) {
                draftId = HashingAndSanitizer.newId("draft");
            }
            if (relativeTestPath == null || relativeTestPath.isBlank()) {
                throw new IllegalArgumentException("relativeTestPath must not be blank");
            }
            if (code == null || code.isBlank()) {
                throw new IllegalArgumentException("code must not be blank");
            }
            // The persisted digest must describe the returned code, even if a provider supplied a hash.
            draftHash = HashingAndSanitizer.sha256Hex(code);
            sourceRefs = sourceRefs == null ? List.of() : List.copyOf(sourceRefs);
        }

        public Candidate(String relativeTestPath, String code, List<String> sourceRefs, String modelName) {
            this(null, relativeTestPath, code, null, sourceRefs, modelName, null);
        }
    }
}
