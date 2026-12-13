package edu.devcheck.local;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import edu.devcheck.contracts.ContentHashes;

import java.io.IOException;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Immutable local Git analysis result comparing a pinned {@code baselineCommitSha} to the worktree.
 * Separates wire-safe change/impact/source facts from local-only sensitive exclusion counts and layer breakdown.
 */
public record ChangeSet(
        String baselineCommitSha,
        String headCommitSha,
        String workingTreeSnapshotId,
        Map<String, String> workingTreeManifest,
        List<DiffFacts.ChangeFact> changes,
        List<DiffFacts.Impact> impacts,
        List<DiffFacts.SourceChunk> sources,
        Map<String, Integer> localSensitiveExcludedCounts,
        Map<DiffFacts.Layer, List<String>> layerPaths,
        List<String> configChangeClues) {

    private static final ObjectMapper MAPPER = createDeterministicMapper();

    public ChangeSet {
        if (baselineCommitSha == null || !baselineCommitSha.matches("^[a-f0-9]{40}$")) {
            throw new IllegalArgumentException("INVALID_INPUT · baselineCommitSha must be 40-char lowercase hex");
        }
        if (headCommitSha == null || !headCommitSha.matches("^[a-f0-9]{40}$")) {
            throw new IllegalArgumentException("INVALID_INPUT · headCommitSha must be 40-char lowercase hex");
        }
        Objects.requireNonNull(workingTreeManifest, "workingTreeManifest");
        Map<String, String> sortedManifest = new TreeMap<>();
        workingTreeManifest.forEach((p, h) -> sortedManifest.put(ContentHashes.relativePath(p), h));
        workingTreeManifest = Collections.unmodifiableMap(sortedManifest);
        String expectedSnapshotId = ContentHashes.manifest(workingTreeManifest);
        if (workingTreeSnapshotId == null || !workingTreeSnapshotId.equals(expectedSnapshotId)) {
            throw new IllegalArgumentException("INVALID_INPUT · workingTreeSnapshotId does not match manifest hash");
        }

        sources = sources == null
                ? List.of()
                : sources.stream().sorted(DiffFacts.SOURCE_ORDER).toList();
        changes = changes == null
                ? List.of()
                : changes.stream().sorted(DiffFacts.CHANGE_ORDER).toList();
        impacts = impacts == null
                ? List.of()
                : impacts.stream().sorted(DiffFacts.IMPACT_ORDER).toList();

        Set<String> sourceIds = new HashSet<>();
        for (DiffFacts.SourceChunk chunk : sources) {
            if (!sourceIds.add(chunk.sourceId())) {
                throw new IllegalArgumentException("INVALID_INPUT · Duplicate sourceId: " + chunk.sourceId());
            }
        }
        Set<String> changeIds = new HashSet<>();
        for (DiffFacts.ChangeFact change : changes) {
            if (!changeIds.add(change.changeId())) {
                throw new IllegalArgumentException("INVALID_INPUT · Duplicate changeId: " + change.changeId());
            }
            for (String ref : change.sourceRefs()) {
                if (!sourceIds.contains(ref)) {
                    throw new IllegalArgumentException("INVALID_INPUT · Unresolved change sourceRef: " + ref);
                }
            }
        }
        Set<String> impactIds = new HashSet<>();
        for (DiffFacts.Impact impact : impacts) {
            if (!impactIds.add(impact.impactId())) {
                throw new IllegalArgumentException("INVALID_INPUT · Duplicate impactId: " + impact.impactId());
            }
            for (String cid : impact.changeIds()) {
                if (!changeIds.contains(cid)) {
                    throw new IllegalArgumentException("INVALID_INPUT · Unresolved impact changeId: " + cid);
                }
            }
            for (String ref : impact.sourceRefs()) {
                if (!sourceIds.contains(ref)) {
                    throw new IllegalArgumentException("INVALID_INPUT · Unresolved impact sourceRef: " + ref);
                }
            }
        }

        Map<String, Integer> cleanCounts = new TreeMap<>();
        if (localSensitiveExcludedCounts != null) {
            localSensitiveExcludedCounts.forEach((reason, count) -> {
                if (reason != null && !reason.isBlank() && count != null && count > 0) {
                    cleanCounts.put(reason, count);
                }
            });
        }
        localSensitiveExcludedCounts = Collections.unmodifiableMap(cleanCounts);

        EnumMap<DiffFacts.Layer, List<String>> cleanLayers = new EnumMap<>(DiffFacts.Layer.class);
        for (DiffFacts.Layer layer : DiffFacts.Layer.values()) {
            List<String> raw = layerPaths == null ? null : layerPaths.get(layer);
            cleanLayers.put(layer, raw == null ? List.of() : raw.stream().distinct().sorted().toList());
        }
        layerPaths = Collections.unmodifiableMap(cleanLayers);

        configChangeClues = configChangeClues == null
                ? List.of()
                : configChangeClues.stream().distinct().sorted().toList();
    }

    public boolean hasAnalyzableNetChanges() {
        return changes.stream().anyMatch(c -> c.type().isNetActive());
    }

    public List<DiffFacts.ChangeFact> activeNetChanges() {
        return changes.stream().filter(c -> c.type().isNetActive()).toList();
    }

    public int totalLocalSensitiveExcluded() {
        return localSensitiveExcludedCounts.values().stream().mapToInt(Integer::intValue).sum();
    }

    public String deterministicIdempotencyKey(List<DiffFacts.CriterionRef> criteria) {
        String criteriaKey = (criteria == null || criteria.isEmpty())
                ? ""
                : criteria.stream()
                        .sorted(Comparator.comparing(DiffFacts.CriterionRef::acId)
                                .thenComparingInt(DiffFacts.CriterionRef::revision))
                        .map(c -> c.acId() + "@" + c.revision())
                        .collect(Collectors.joining(","));
        String changeFingerprint = changes.stream()
                .map(c -> c.changeId() + ":" + c.type() + ":" + c.path())
                .collect(Collectors.joining("|"));
        return "chgjob-" + ContentHashes.utf8(
                baselineCommitSha + "\0" + workingTreeSnapshotId + "\0" + criteriaKey + "\0" + changeFingerprint)
                .substring(0, 24);
    }

    public DiffFacts.ChangeJobPayload toChangeJob() {
        return toChangeJob(null, List.of());
    }

    public DiffFacts.ChangeJobPayload toChangeJob(String idempotencyKey, List<DiffFacts.CriterionRef> criteria) {
        List<DiffFacts.CriterionRef> sortedCriteria = (criteria == null || criteria.isEmpty())
                ? List.of()
                : criteria.stream()
                        .sorted(Comparator.comparing(DiffFacts.CriterionRef::acId)
                                .thenComparingInt(DiffFacts.CriterionRef::revision))
                        .toList();
        String key = (idempotencyKey == null || idempotencyKey.isBlank())
                ? deterministicIdempotencyKey(sortedCriteria)
                : idempotencyKey;
        return new DiffFacts.ChangeJobPayload(
                baselineCommitSha,
                workingTreeSnapshotId,
                key,
                changes,
                impacts,
                sources,
                sortedCriteria);
    }

    public JsonNode toChangeJobJson() throws IOException {
        return toChangeJobJson(null, List.of());
    }

    public JsonNode toChangeJobJson(String idempotencyKey, List<DiffFacts.CriterionRef> criteria) throws IOException {
        String raw = toChangeJobJsonString(idempotencyKey, criteria);
        return MAPPER.readTree(raw);
    }

    public String toChangeJobJsonString() throws IOException {
        return toChangeJobJsonString(null, List.of());
    }

    public String toChangeJobJsonString(String idempotencyKey, List<DiffFacts.CriterionRef> criteria)
            throws IOException {
        DiffFacts.ChangeJobPayload payload = toChangeJob(idempotencyKey, criteria);
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        DefaultPrettyPrinter.Indenter lfIndenter = new DefaultIndenter("  ", "\n");
        printer.indentObjectsWith(lfIndenter);
        printer.indentArraysWith(lfIndenter);
        String json = MAPPER.writer(printer).writeValueAsString(payload) + "\n";
        Workspace.checkPublicText(json);
        DiffFacts.validatePayloadIntegrity(MAPPER.readTree(json), false);
        return json;
    }

    private static ObjectMapper createDeterministicMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        return mapper;
    }
}
