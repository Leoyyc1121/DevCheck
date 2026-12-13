package edu.devcheck.local;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.contracts.ContentHashes;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministic Git diff facts, 0.3 contract payloads, reference integrity validation,
 * and backward-compatible 0.2 legacy payload reader / source locator.
 */
public final class DiffFacts {
    public static final int MAX_WIRE_CHUNK_CHARS = 32_768;
    public static final int DEFAULT_SNIPPET_CHAR_CAP = 16_384;

    private DiffFacts() {
    }

    /** Canonical 4-layer Git provenance order: COMMITTED -> STAGED -> UNSTAGED -> UNTRACKED. */
    public enum Layer {
        COMMITTED,
        STAGED,
        UNSTAGED,
        UNTRACKED;

        public static List<Layer> canonicalize(Iterable<Layer> rawLayers) {
            EnumSet<Layer> set = EnumSet.noneOf(Layer.class);
            if (rawLayers != null) {
                for (Layer layer : rawLayers) {
                    if (layer != null) {
                        set.add(layer);
                    }
                }
            }
            return List.copyOf(set);
        }
    }

    public enum ChangeType {
        ADDED,
        MODIFIED,
        DELETED,
        RENAMED,
        SKIPPED,
        NO_NET_CHANGE;

        public boolean isNetActive() {
            return this == ADDED || this == MODIFIED || this == DELETED || this == RENAMED;
        }
    }

    public enum SkipReason {
        BINARY,
        OVERSIZE,
        EXCLUDED,
        SYMLINK,
        UNREADABLE
    }

    public enum SourceSide {
        BASELINE,
        WORKTREE
    }

    public enum SensitiveReason {
        ENV_FILE,
        CREDENTIAL_FILE,
        SECRET_CONTENT
    }

    public enum LocationStatus {
        LOCATED,
        UNLOCATABLE
    }

    @JsonPropertyOrder({"sourceId", "path", "startLine", "text", "side"})
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record SourceChunk(
            @JsonProperty("sourceId") String sourceId,
            @JsonProperty("path") String path,
            @JsonProperty("startLine") int startLine,
            @JsonProperty("text") String text,
            @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("side") SourceSide side) {

        @JsonCreator
        public SourceChunk {
            if (sourceId == null || sourceId.isBlank()) {
                throw new IllegalArgumentException("INVALID_INPUT · sourceId must be non-blank");
            }
            path = ContentHashes.relativePath(Objects.requireNonNull(path, "path"));
            if (startLine < 1) {
                throw new IllegalArgumentException("INVALID_INPUT · startLine must be >= 1");
            }
            Objects.requireNonNull(text, "text");
            if (text.codePointCount(0, text.length()) > MAX_WIRE_CHUNK_CHARS) {
                throw new IllegalArgumentException("INVALID_INPUT · SourceChunk text exceeds 32768 chars");
            }
        }

        public static SourceChunk of(SourceSide side, String path, int startLine, String text) {
            Objects.requireNonNull(side, "side is required for 0.3 SourceChunk");
            String cleanPath = ContentHashes.relativePath(path);
            String id = deterministicSourceId(side, cleanPath, startLine, text);
            return new SourceChunk(id, cleanPath, startLine, text, side);
        }

        public static String deterministicSourceId(SourceSide side, String path, int startLine, String text) {
            String sideToken = side == null ? "LEGACY" : side.name();
            return "src-" + ContentHashes.utf8(sideToken + "\0" + path + "\0" + startLine + "\0" + text)
                    .substring(0, 16);
        }
    }

    @JsonPropertyOrder({"changeId", "path", "type", "layers", "oldPath", "skipReason", "sourceRefs"})
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ChangeFact(
            @JsonProperty("changeId") String changeId,
            @JsonProperty("path") String path,
            @JsonProperty("type") ChangeType type,
            @JsonProperty("layers") List<Layer> layers,
            @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("oldPath") String oldPath,
            @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("skipReason") SkipReason skipReason,
            @JsonProperty("sourceRefs") List<String> sourceRefs) {

        @JsonCreator
        public ChangeFact {
            if (changeId == null || changeId.isBlank()) {
                throw new IllegalArgumentException("INVALID_INPUT · changeId must be non-blank");
            }
            path = ContentHashes.relativePath(Objects.requireNonNull(path, "path"));
            Objects.requireNonNull(type, "type");
            layers = Layer.canonicalize(layers);
            if (oldPath != null) {
                oldPath = ContentHashes.relativePath(oldPath);
            }
            if (type == ChangeType.RENAMED && (oldPath == null || oldPath.isBlank())) {
                throw new IllegalArgumentException("INVALID_INPUT · RENAMED ChangeFact requires oldPath");
            }
            if (type != ChangeType.RENAMED && oldPath != null) {
                throw new IllegalArgumentException("INVALID_INPUT · oldPath is only valid for RENAMED");
            }
            if (type != ChangeType.SKIPPED && skipReason != null) {
                throw new IllegalArgumentException("INVALID_INPUT · skipReason is only valid for SKIPPED");
            }
            sourceRefs = sourceRefs == null ? List.of() : List.copyOf(sourceRefs);
            for (String ref : sourceRefs) {
                if (ref == null || ref.isBlank()) {
                    throw new IllegalArgumentException("INVALID_INPUT · blank sourceRef in ChangeFact");
                }
            }
        }

        public static ChangeFact of03(
                String path,
                ChangeType type,
                Iterable<Layer> layers,
                String oldPath,
                SkipReason skipReason,
                List<String> sourceRefs) {
            if (type == ChangeType.SKIPPED && skipReason == null) {
                throw new IllegalArgumentException("INVALID_INPUT · SKIPPED ChangeFact requires skipReason");
            }
            String cleanPath = ContentHashes.relativePath(path);
            String cleanOld = oldPath == null ? null : ContentHashes.relativePath(oldPath);
            String id = deterministicChangeId(type, cleanPath, cleanOld);
            return new ChangeFact(id, cleanPath, type, Layer.canonicalize(layers), cleanOld, skipReason, sourceRefs);
        }

        public static String deterministicChangeId(ChangeType type, String path, String oldPath) {
            return "chg-" + ContentHashes.utf8(
                    type.name() + "\0" + path + "\0" + (oldPath == null ? "" : oldPath)).substring(0, 12);
        }
    }

    @JsonPropertyOrder({"impactId", "path", "reason", "changeIds", "sourceRefs"})
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record Impact(
            @JsonProperty("impactId") String impactId,
            @JsonProperty("path") String path,
            @JsonProperty("reason") String reason,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) @JsonProperty("changeIds") List<String> changeIds,
            @JsonProperty("sourceRefs") List<String> sourceRefs) {

        @JsonCreator
        public Impact {
            if (impactId == null || impactId.isBlank()) {
                throw new IllegalArgumentException("INVALID_INPUT · impactId must be non-blank");
            }
            path = ContentHashes.relativePath(Objects.requireNonNull(path, "path"));
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("INVALID_INPUT · impact reason must be non-blank");
            }
            changeIds = changeIds == null ? List.of() : List.copyOf(changeIds);
            for (String cid : changeIds) {
                if (cid == null || cid.isBlank()) {
                    throw new IllegalArgumentException("INVALID_INPUT · blank changeId in Impact");
                }
            }
            sourceRefs = sourceRefs == null ? List.of() : List.copyOf(sourceRefs);
            for (String ref : sourceRefs) {
                if (ref == null || ref.isBlank()) {
                    throw new IllegalArgumentException("INVALID_INPUT · blank sourceRef in Impact");
                }
            }
        }

        public static Impact of03(String path, String reason, List<String> changeIds, List<String> sourceRefs) {
            if (changeIds == null || changeIds.isEmpty()) {
                throw new IllegalArgumentException("INVALID_INPUT · 0.3 Impact requires non-empty changeIds");
            }
            if (sourceRefs == null || sourceRefs.isEmpty()) {
                throw new IllegalArgumentException("INVALID_INPUT · 0.3 Impact requires non-empty sourceRefs");
            }
            String cleanPath = ContentHashes.relativePath(path);
            List<String> sortedChanges = changeIds.stream().distinct().sorted().toList();
            List<String> sortedRefs = sourceRefs.stream().distinct().sorted().toList();
            String id = "imp-" + ContentHashes.utf8(cleanPath + "\0" + String.join(",", sortedChanges)).substring(0, 12);
            return new Impact(id, cleanPath, reason, sortedChanges, sortedRefs);
        }
    }

    @JsonPropertyOrder({"acId", "revision"})
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CriterionRef(
            @JsonProperty("acId") String acId,
            @JsonProperty("revision") int revision) {
        @JsonCreator
        public CriterionRef {
            if (acId == null || acId.isBlank() || acId.length() > 128) {
                throw new IllegalArgumentException("INVALID_INPUT · acId must be 1..128 chars");
            }
            if (revision < 1) {
                throw new IllegalArgumentException("INVALID_INPUT · criterion revision must be >= 1");
            }
        }
    }

    @JsonPropertyOrder({
            "baselineCommitSha", "workingTreeSnapshotId", "idempotencyKey",
            "changes", "impacts", "sources", "criteria"
    })
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ChangeJobPayload(
            @JsonProperty("baselineCommitSha") String baselineCommitSha,
            @JsonProperty("workingTreeSnapshotId") String workingTreeSnapshotId,
            @JsonProperty("idempotencyKey") String idempotencyKey,
            @JsonProperty("changes") List<ChangeFact> changes,
            @JsonProperty("impacts") List<Impact> impacts,
            @JsonProperty("sources") List<SourceChunk> sources,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) @JsonProperty("criteria") List<CriterionRef> criteria) {

        @JsonCreator
        public ChangeJobPayload {
            if (baselineCommitSha == null || !baselineCommitSha.matches("^[a-f0-9]{40}$")) {
                throw new IllegalArgumentException("INVALID_INPUT · baselineCommitSha must be 40-char lowercase hex");
            }
            if (workingTreeSnapshotId == null || workingTreeSnapshotId.isBlank() || workingTreeSnapshotId.length() > 128) {
                throw new IllegalArgumentException("INVALID_INPUT · invalid workingTreeSnapshotId");
            }
            if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 256) {
                throw new IllegalArgumentException("INVALID_INPUT · invalid idempotencyKey");
            }
            changes = changes == null ? List.of() : List.copyOf(changes);
            impacts = impacts == null ? List.of() : List.copyOf(impacts);
            sources = sources == null ? List.of() : List.copyOf(sources);
            criteria = criteria == null ? List.of() : List.copyOf(criteria);
        }
    }

    /**
     * Resolution of a sourceRef in either a 0.3 payload (with archived sources & side)
     * or a legacy 0.2 payload (which may lack side or lack archived sources altogether).
     * Never guesses side or fabricates file locations when archived sources are missing.
     */
    public record SourceResolution(
            LocationStatus status,
            String sourceId,
            String path,
            Integer startLine,
            String text,
            SourceSide side,
            String reason) {

        public boolean isLocated() {
            return status == LocationStatus.LOCATED;
        }
    }

    /** Bounded snippet builder that records explicit truncation explanation when a valid <=256 KiB file exceeds cap. */
    public static SourceChunk buildSnippetChunk(
            SourceSide side,
            String path,
            String fullText,
            int focusLine1Based,
            int totalBytes) {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(fullText, "fullText");
        if (fullText.codePointCount(0, fullText.length()) <= DEFAULT_SNIPPET_CHAR_CAP) {
            return SourceChunk.of(side, path, 1, fullText);
        }
        List<String> lines = splitLinesPreservingOrder(fullText);
        int totalLines = Math.max(1, lines.size());
        int startLine = Math.max(1, Math.min(focusLine1Based - 5, totalLines));
        String suffixTemplate = "\n... [TRUNCATED: full file has " + totalLines + " lines (" + totalBytes
                + " bytes); snippet bounded to " + DEFAULT_SNIPPET_CHAR_CAP + " chars starting at line "
                + startLine + "]";
        int budget = DEFAULT_SNIPPET_CHAR_CAP - suffixTemplate.codePointCount(0, suffixTemplate.length());
        StringBuilder sb = new StringBuilder();
        int used = 0;
        for (int idx = startLine - 1; idx < lines.size(); idx++) {
            String lineWithBreak = idx + 1 < lines.size() ? lines.get(idx) + "\n" : lines.get(idx);
            int lineCodePoints = lineWithBreak.codePointCount(0, lineWithBreak.length());
            if (used + lineCodePoints > budget) {
                if (used == 0) {
                    int endOffset = lineWithBreak.offsetByCodePoints(0, Math.min(budget, lineCodePoints));
                    sb.append(lineWithBreak, 0, endOffset);
                }
                break;
            }
            sb.append(lineWithBreak);
            used += lineCodePoints;
        }
        String bounded = sb.toString().stripTrailing() + suffixTemplate;
        return SourceChunk.of(side, path, startLine, bounded);
    }

    static List<String> splitLinesPreservingOrder(String text) {
        if (text.isEmpty()) {
            return List.of("");
        }
        List<String> result = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                int end = (i > start && text.charAt(i - 1) == '\r') ? i - 1 : i;
                result.add(text.substring(start, end));
                start = i + 1;
            }
        }
        if (start < text.length()) {
            String tail = text.substring(start);
            if (tail.endsWith("\r")) {
                tail = tail.substring(0, tail.length() - 1);
            }
            result.add(tail);
        }
        return result;
    }

    public static int firstDifferingLine(String baselineText, String worktreeText) {
        List<String> baseLines = splitLinesPreservingOrder(baselineText);
        List<String> workLines = splitLinesPreservingOrder(worktreeText);
        int common = Math.min(baseLines.size(), workLines.size());
        for (int i = 0; i < common; i++) {
            if (!baseLines.get(i).equals(workLines.get(i))) {
                return i + 1;
            }
        }
        return common + 1;
    }

    /**
     * Resolves a sourceRef against a 0.2 or 0.3 ChangeJob / ChangeReport JSON payload.
     * If archived {@code sources} are absent (legacy 0.2 report) or do not contain {@code sourceRef},
     * returns {@link LocationStatus#UNLOCATABLE} with an explicit reason instead of guessing.
     * If {@code side} is omitted on a legacy 0.2 chunk, keeps {@code side == null} without guessing.
     */
    public static SourceResolution resolveSourceLocation(JsonNode payload, String sourceRef) {
        if (sourceRef == null || sourceRef.isBlank()) {
            return new SourceResolution(
                    LocationStatus.UNLOCATABLE,
                    sourceRef,
                    null,
                    null,
                    null,
                    null,
                    "UNLOCATABLE · sourceRef 为空，无法定位来源片段");
        }
        if (payload == null || !payload.isObject()) {
            return new SourceResolution(
                    LocationStatus.UNLOCATABLE,
                    sourceRef,
                    null,
                    null,
                    null,
                    null,
                    "UNLOCATABLE · 报告对象缺失，无法定位来源片段");
        }
        JsonNode sourcesNode = payload.get("sources");
        if (sourcesNode == null || sourcesNode.isNull() || sourcesNode.isMissingNode()) {
            return new SourceResolution(
                    LocationStatus.UNLOCATABLE,
                    sourceRef,
                    null,
                    null,
                    null,
                    null,
                    "UNLOCATABLE · 旧版 0.2 报告未归档 sources 片段，无法定位历史行号与文本");
        }
        if (!sourcesNode.isArray()) {
            return new SourceResolution(
                    LocationStatus.UNLOCATABLE,
                    sourceRef,
                    null,
                    null,
                    null,
                    null,
                    "UNLOCATABLE · sources 字段格式非法");
        }
        for (JsonNode chunk : sourcesNode) {
            if (sourceRef.equals(chunk.path("sourceId").asText(null))) {
                String rawPath = chunk.path("path").asText(null);
                int startLine = chunk.path("startLine").asInt(-1);
                JsonNode textNode = chunk.get("text");
                if (rawPath == null || rawPath.isBlank() || startLine < 1 || textNode == null || !textNode.isTextual()) {
                    return new SourceResolution(
                            LocationStatus.UNLOCATABLE,
                            sourceRef,
                            null,
                            null,
                            null,
                            null,
                            "UNLOCATABLE · 归档片段元数据不完整");
                }
                String normalizedPath;
                try {
                    normalizedPath = ContentHashes.relativePath(rawPath);
                } catch (IllegalArgumentException e) {
                    return new SourceResolution(
                            LocationStatus.UNLOCATABLE,
                            sourceRef,
                            null,
                            null,
                            null,
                            null,
                            "UNLOCATABLE · 归档片段路径非法");
                }
                SourceSide side = null;
                JsonNode sideNode = chunk.get("side");
                if (sideNode != null && !sideNode.isNull()) {
                    String sideText = sideNode.asText("");
                    if ("BASELINE".equals(sideText) || "WORKTREE".equals(sideText)) {
                        side = SourceSide.valueOf(sideText);
                    } else {
                        return new SourceResolution(
                                LocationStatus.UNLOCATABLE,
                                sourceRef,
                                null,
                                null,
                                null,
                                null,
                                "UNLOCATABLE · 未知片段侧别: " + sideText);
                    }
                }
                return new SourceResolution(
                        LocationStatus.LOCATED,
                        sourceRef,
                        normalizedPath,
                        startLine,
                        textNode.asText(),
                        side,
                        null);
            }
        }
        return new SourceResolution(
                LocationStatus.UNLOCATABLE,
                sourceRef,
                null,
                null,
                null,
                null,
                "UNLOCATABLE · 当前批次 sources 中不存在引用 " + sourceRef);
    }

    /**
     * Validates cross-entity reference and contract invariants on a ChangeJob or ChangeReport JSON node.
     * Enforces:
     * 1. Every {@code type == "SKIPPED"} ChangeFact carries a valid {@code skipReason} (unless {@code allowLegacy02 == true}
     *    where 0.2 records predate skipReason; in strict 0.3 mode it is mandatory, and in ALL modes {@code skipReason}
     *    on non-SKIPPED facts is rejected).
     * 2. Duplicate changeId / impactId / sourceId values are rejected.
     * 3. Whenever {@code sources} is present (mandatory on ChangeJob, optional on legacy 0.2 ChangeReport),
     *    every {@code sourceRefs} entry in {@code changes}, {@code impacts}, and {@code suggestedChecks}
     *    MUST exist in {@code sources}.
     * 4. Every {@code changeIds} entry on {@code impacts} or {@code suggestedChecks} MUST exist in {@code changes}.
     * 5. Every {@code possibleImpactIds} entry on {@code suggestedChecks} MUST exist in {@code impacts}.
     */
    public static void validatePayloadIntegrity(JsonNode payload, boolean allowLegacy02) throws IOException {
        if (payload == null || !payload.isObject()) {
            throw new IOException("INVALID_INPUT · Payload must be a JSON object");
        }
        boolean isReport = payload.has("reportId") || payload.has("suggestedChecks");
        boolean hasSources = payload.has("sources") && !payload.get("sources").isNull();
        if (!isReport && !hasSources) {
            throw new IOException("INVALID_INPUT · ChangeJob requires sources array");
        }

        Set<String> sourceIds = new HashSet<>();
        Map<String, SourceSide> sourceSides = new HashMap<>();
        if (hasSources) {
            JsonNode sources = payload.get("sources");
            if (!sources.isArray()) {
                throw new IOException("INVALID_INPUT · sources must be an array");
            }
            for (JsonNode src : sources) {
                String sid = requireNonBlank(src, "sourceId", "SourceChunk");
                if (!sourceIds.add(sid)) {
                    throw new IOException("INVALID_INPUT · Duplicate sourceId: " + sid);
                }
                String path = requireNonBlank(src, "path", "SourceChunk");
                try {
                    ContentHashes.relativePath(path);
                } catch (IllegalArgumentException e) {
                    throw new IOException("PATH_OUTSIDE_PROJECT · Invalid SourceChunk path: " + path);
                }
                if (!src.path("startLine").isIntegralNumber() || src.path("startLine").asInt() < 1) {
                    throw new IOException("INVALID_INPUT · SourceChunk.startLine must be >= 1");
                }
                JsonNode textNode = src.get("text");
                if (textNode == null || !textNode.isTextual()
                        || textNode.asText().codePointCount(0, textNode.asText().length()) > MAX_WIRE_CHUNK_CHARS) {
                    throw new IOException("INVALID_INPUT · Invalid SourceChunk.text");
                }
                Workspace.checkPublicText(textNode.asText());
                if (src.has("side") && !src.get("side").isNull()) {
                    String sideVal = src.get("side").asText("");
                    try {
                        sourceSides.put(sid, SourceSide.valueOf(sideVal));
                    } catch (IllegalArgumentException e) {
                        throw new IOException("INVALID_INPUT · Invalid SourceChunk.side: " + sideVal);
                    }
                } else if (!allowLegacy02) {
                    throw new IOException("INVALID_INPUT · 0.3 SourceChunk requires side");
                }
            }
        }

        Set<String> changeIds = new HashSet<>();
        JsonNode changes = payload.get("changes");
        if (changes == null || !changes.isArray()) {
            throw new IOException("INVALID_INPUT · changes must be an array");
        }
        for (JsonNode chg : changes) {
            String cid = requireNonBlank(chg, "changeId", "ChangeFact");
            if (!changeIds.add(cid)) {
                throw new IOException("INVALID_INPUT · Duplicate changeId: " + cid);
            }
            String path = requireNonBlank(chg, "path", "ChangeFact");
            validateWirePathNotSensitiveOrOutside(path);
            String typeStr = requireNonBlank(chg, "type", "ChangeFact");
            ChangeType type;
            try {
                type = ChangeType.valueOf(typeStr);
            } catch (IllegalArgumentException e) {
                throw new IOException("INVALID_INPUT · Invalid ChangeFact.type: " + typeStr);
            }
            boolean hasSkipReason = chg.has("skipReason") && !chg.get("skipReason").isNull();
            if (type == ChangeType.SKIPPED) {
                if (!hasSkipReason && !allowLegacy02) {
                    throw new IOException("INVALID_INPUT · SKIPPED ChangeFact requires skipReason: " + cid);
                }
                if (hasSkipReason) {
                    String sr = chg.get("skipReason").asText("");
                    try {
                        SkipReason.valueOf(sr);
                    } catch (IllegalArgumentException e) {
                        throw new IOException("INVALID_INPUT · Invalid skipReason: " + sr);
                    }
                }
            } else if (hasSkipReason) {
                throw new IOException("INVALID_INPUT · skipReason forbidden when type=" + type);
            }
            if (chg.has("oldPath") && !chg.get("oldPath").isNull()) {
                if (type != ChangeType.RENAMED) {
                    throw new IOException("INVALID_INPUT · oldPath forbidden when type=" + type);
                }
                validateWirePathNotSensitiveOrOutside(chg.get("oldPath").asText(""));
            } else if (type == ChangeType.RENAMED) {
                throw new IOException("INVALID_INPUT · RENAMED ChangeFact requires oldPath: " + cid);
            }
            verifySourceRefs(chg.get("sourceRefs"), hasSources, sourceIds, "ChangeFact " + cid);
        }

        Set<String> impactIds = new HashSet<>();
        JsonNode impacts = payload.get("impacts");
        if (impacts == null || !impacts.isArray()) {
            throw new IOException("INVALID_INPUT · impacts must be an array");
        }
        for (JsonNode imp : impacts) {
            String iid = requireNonBlank(imp, "impactId", "Impact");
            if (!impactIds.add(iid)) {
                throw new IOException("INVALID_INPUT · Duplicate impactId: " + iid);
            }
            validateWirePathNotSensitiveOrOutside(requireNonBlank(imp, "path", "Impact"));
            requireNonBlank(imp, "reason", "Impact");
            verifySourceRefs(imp.get("sourceRefs"), hasSources, sourceIds, "Impact " + iid);
            if (imp.has("changeIds") && !imp.get("changeIds").isNull()) {
                JsonNode cids = imp.get("changeIds");
                if (!cids.isArray() || cids.isEmpty()) {
                    throw new IOException("INVALID_INPUT · Impact.changeIds must be non-empty when present");
                }
                for (JsonNode ref : cids) {
                    String refId = ref.asText("");
                    if (refId.isBlank() || !changeIds.contains(refId)) {
                        throw new IOException("INVALID_INPUT · Unknown changeId '" + refId + "' in Impact " + iid);
                    }
                }
            } else if (!allowLegacy02) {
                throw new IOException("INVALID_INPUT · 0.3 Impact requires changeIds: " + iid);
            }
        }

        if (payload.has("suggestedChecks") && !payload.get("suggestedChecks").isNull()) {
            JsonNode checks = payload.get("suggestedChecks");
            if (!checks.isArray()) {
                throw new IOException("INVALID_INPUT · suggestedChecks must be an array");
            }
            for (int i = 0; i < checks.size(); i++) {
                JsonNode sug = checks.get(i);
                requireNonBlank(sug, "text", "Suggestion[" + i + "]");
                verifySourceRefs(sug.get("sourceRefs"), hasSources, sourceIds, "Suggestion[" + i + "]");
                if (sug.has("changeIds") && !sug.get("changeIds").isNull()) {
                    JsonNode cids = sug.get("changeIds");
                    if (!cids.isArray() || cids.isEmpty()) {
                        throw new IOException("INVALID_INPUT · Suggestion.changeIds must be a non-empty array");
                    }
                    for (JsonNode ref : cids) {
                        String refId = ref.asText("");
                        if (refId.isBlank() || !changeIds.contains(refId)) {
                            throw new IOException(
                                    "INVALID_INPUT · Unknown changeId '" + refId + "' in Suggestion[" + i + "]");
                        }
                    }
                }
                if (sug.has("possibleImpactIds") && !sug.get("possibleImpactIds").isNull()) {
                    JsonNode iids = sug.get("possibleImpactIds");
                    if (!iids.isArray()) {
                        throw new IOException("INVALID_INPUT · Suggestion.possibleImpactIds must be an array");
                    }
                    for (JsonNode ref : iids) {
                        String refId = ref.asText("");
                        if (refId.isBlank() || !impactIds.contains(refId)) {
                            throw new IOException("INVALID_INPUT · Unknown possibleImpactId '" + refId
                                    + "' in Suggestion[" + i + "]");
                        }
                    }
                }
            }
        }
    }

    private static void verifySourceRefs(
            JsonNode refsNode,
            boolean hasSources,
            Set<String> allowedSourceIds,
            String owner) throws IOException {
        if (refsNode == null || !refsNode.isArray()) {
            throw new IOException("INVALID_INPUT · Missing sourceRefs array on " + owner);
        }
        for (JsonNode refNode : refsNode) {
            if (!refNode.isTextual() || refNode.asText().isBlank()) {
                throw new IOException("INVALID_INPUT · Blank sourceRef on " + owner);
            }
            String ref = refNode.asText();
            if (hasSources && !allowedSourceIds.contains(ref)) {
                throw new IOException("INVALID_INPUT · Unresolved sourceRef '" + ref + "' on " + owner);
            }
        }
    }

    private static String requireNonBlank(JsonNode obj, String field, String owner) throws IOException {
        JsonNode node = obj == null ? null : obj.get(field);
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            throw new IOException("INVALID_INPUT · Missing or blank '" + field + "' on " + owner);
        }
        return node.asText();
    }

    private static void validateWirePathNotSensitiveOrOutside(String rawPath) throws IOException {
        String normalized;
        try {
            normalized = ContentHashes.relativePath(rawPath);
        } catch (IllegalArgumentException e) {
            throw new IOException("PATH_OUTSIDE_PROJECT · Invalid relative path: " + rawPath);
        }
        if (normalized.equals(".git") || normalized.startsWith(".git/") || classifySensitivePath(normalized) != null) {
            throw new IOException("PATH_OUTSIDE_PROJECT · Sensitive or .git path forbidden on wire: " + normalized);
        }
    }

    /**
     * Classifies whether a project-relative path has any sensitive filename/directory segment.
     * Returns {@code null} when non-sensitive.
     */
    public static SensitiveReason classifySensitivePath(String relativePath) {
        String normalized = relativePath.replace('\\', '/');
        for (String seg : normalized.split("/")) {
            if (seg.isEmpty()) {
                continue;
            }
            String lower = seg.toLowerCase(java.util.Locale.ROOT);
            if (lower.equals(".env") || lower.startsWith(".env.")) {
                return SensitiveReason.ENV_FILE;
            }
            if (lower.equals("settings.xml")
                    || lower.equals(".npmrc")
                    || lower.equals(".netrc")
                    || lower.equals(".pypirc")
                    || lower.equals(".aws")
                    || lower.equals(".ssh")
                    || lower.equals(".gnupg")
                    || lower.equals("id_rsa")
                    || lower.equals("id_ed25519")
                    || lower.contains("credential")
                    || lower.contains("secret")
                    || lower.contains("keystore")
                    || lower.contains("private_key")
                    || lower.endsWith(".pem")
                    || lower.endsWith(".key")
                    || lower.endsWith(".p12")
                    || lower.endsWith(".pfx")
                    || lower.endsWith(".jks")) {
                return SensitiveReason.CREDENTIAL_FILE;
            }
        }
        return null;
    }

    public static final Comparator<ChangeFact> CHANGE_ORDER = Comparator
            .comparing(ChangeFact::path)
            .thenComparing(c -> c.type().name())
            .thenComparing(ChangeFact::oldPath, Comparator.nullsFirst(Comparator.naturalOrder()));

    public static final Comparator<Impact> IMPACT_ORDER = Comparator
            .comparing(Impact::path)
            .thenComparing(Impact::impactId);

    public static final Comparator<SourceChunk> SOURCE_ORDER = Comparator
            .comparing(SourceChunk::path)
            .thenComparing(s -> s.side() == null ? "" : s.side().name())
            .thenComparingInt(SourceChunk::startLine)
            .thenComparing(SourceChunk::sourceId);
}
