package edu.devcheck.server.spi;

import edu.devcheck.contracts.AnalysisHandler;
import edu.devcheck.server.dto.ApiDtos.ChangeFactDto;
import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.ImpactDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.SuggestionDto;
import edu.devcheck.server.support.HashingAndSanitizer;

import java.util.List;
import java.util.Map;

/**
 * Public SPI port for M3 (DEV-007) Git change impact and verification suggestion handlers.
 */
@FunctionalInterface
public interface ChangeJobHandler extends AnalysisHandler<ChangeJobHandler.Input, ChangeJobHandler.Candidate> {

    record Input(
            ProjectDto project,
            ChangeJobDto jobRequest,
            List<CriterionDto> criteria,
            Map<String, String> metadata) {
        public Input {
            criteria = List.copyOf(criteria);
            metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }
    }

    record Candidate(
            String reportId,
            List<ChangeFactDto> changes,
            List<ImpactDto> impacts,
            List<SuggestionDto> suggestedChecks,
            String modelName,
            String suggestionStatus,
            String suggestionReason) {
        public Candidate(String id, List<ChangeFactDto> changes, List<ImpactDto> impacts,
                         List<SuggestionDto> suggestions, String modelName) {
            this(id, changes, impacts, suggestions, modelName, null, null);
        }

        public Candidate {
            if (reportId == null || reportId.isBlank()) {
                reportId = HashingAndSanitizer.newId("change");
            }
            changes = changes == null ? List.of() : List.copyOf(changes);
            impacts = impacts == null ? List.of() : List.copyOf(impacts);
            suggestedChecks = suggestedChecks == null ? List.of() : List.copyOf(suggestedChecks);
        }

        public Candidate(List<ChangeFactDto> changes, List<ImpactDto> impacts,
                         List<SuggestionDto> suggestedChecks, String modelName) {
            this(null, changes, impacts, suggestedChecks, modelName);
        }
    }
}
