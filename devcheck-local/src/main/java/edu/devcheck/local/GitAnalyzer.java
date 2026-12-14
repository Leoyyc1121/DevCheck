package edu.devcheck.local;

import edu.devcheck.contracts.ContentHashes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Multi-layer Git worktree diff and 1-hop Java impact analyzer (DEV-006: AC-02, AC-14, AC-15, AC-16).
 *
 * <p>Inspects {@code COMMITTED} ({@code baseline -> HEAD}), {@code STAGED} ({@code HEAD -> index}),
 * {@code UNSTAGED} ({@code index -> worktree}), and {@code UNTRACKED} ({@code worktree} untracked/ignored)
 * separately from the net {@code baselineCommitSha -> worktree} state. Never reduces comparison to
 * {@code git diff HEAD}.
 */
public final class GitAnalyzer {
    private static final int BINARY_SNIFF_BYTES = 8192;
    private static final double RENAME_SIMILARITY_THRESHOLD = 0.60;
    private static final double GIT_HINT_MIN_SIMILARITY = 0.45;

    private static final Set<String> IGNORED_DIRS = Set.of(
            "target", "build", "out", "node_modules", "dist", "vendor");

    private static final Pattern TEXT_EXTENSIONS = Pattern.compile(
            ".*\\.(java|kt|xml|properties|yml|yaml|json|toml|gradle|sql|txt|md|css|html|js|ts|conf|ini)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern SECRET_CONTENT_PATTERN = Pattern.compile(
            "(?i)-----BEGIN [^\\n]*PRIVATE KEY"
                    + "|(?:password|passwd|api[_-]?key|secret|authorization|access[_-]?token)[\"']?\\s*[:=]\\s*[\"']?[^\\s\"'$<>]+"
                    + "|\\b(?:gh[pousr]_|sk-)[A-Za-z0-9_-]{16,}");

    public static final class GitAnalysisException extends IOException {
        private final String code;

        public GitAnalysisException(String code, String detail) {
            super(code + " · " + detail);
            this.code = Objects.requireNonNull(code, "code");
        }

        public GitAnalysisException(String code, String detail, Throwable cause) {
            super(code + " · " + detail, cause);
            this.code = Objects.requireNonNull(code, "code");
        }

        public String code() {
            return code;
        }
    }

    /**
     * Resolves a local branch name to an immutable 40-char lowercase commit SHA via {@link GitBoundary}.
     */
    public String resolveBaseline(Path repository, String branchName) throws IOException, InterruptedException {
        Workspace workspace = openValidatedRepositoryWorkspace(repository);
        if (branchName == null || branchName.isBlank() || branchName.startsWith("-")) {
            throw new GitAnalysisException("INVALID_INPUT", "分支名称不能为空或以 '-' 开头");
        }
        GitBoundary boundary = new GitBoundary(workspace);
        if (!boundary.isRepository()) {
            throw new GitAnalysisException("INVALID_INPUT", "所选目录不是独立的 Git 仓库根目录");
        }
        try {
            return boundary.resolveBaseline(branchName);
        } catch (IOException e) {
            throw new GitAnalysisException("INVALID_INPUT", "无法解析本地分支基准 SHA: " + branchName, e);
        }
    }

    /**
     * Validates that a candidate path stays strictly inside the validated project root without symlinks or excluded/sensitive segments.
     */
    public Path requireInsideRepository(Path repository, String candidateRelativePath) throws IOException {
        Workspace workspace = openValidatedRepositoryWorkspace(repository);
        if (candidateRelativePath == null || candidateRelativePath.isBlank()) {
            throw new GitAnalysisException("PATH_OUTSIDE_PROJECT", "路径不能为空");
        }
        try {
            return workspace.requireInsideRoot(candidateRelativePath);
        } catch (IOException e) {
            throw new GitAnalysisException("PATH_OUTSIDE_PROJECT", "路径越界或命中排除/链接项: " + candidateRelativePath, e);
        }
    }

    /**
     * Compares a pinned 40-hex {@code baselineCommitSha} (or local branch name resolved first to a 40-hex SHA)
     * against the current working tree while preserving all 4 Git change layers.
     */
    public ChangeSet compareToWorktree(Path repository, String baselineBranchOrSha)
            throws IOException, InterruptedException {
        Workspace workspace = openValidatedRepositoryWorkspace(repository);
        return compareToWorktree(workspace, baselineBranchOrSha);
    }

    public ChangeSet compareToWorktree(Workspace workspace, String baselineBranchOrSha)
            throws IOException, InterruptedException {
        if (workspace == null) {
            throw new GitAnalysisException("INVALID_INPUT", "Workspace 不能为空");
        }
        GitBoundary boundary = new GitBoundary(workspace);
        if (!boundary.isRepository()) {
            throw new GitAnalysisException("INVALID_INPUT", "目录不是独立的 Git 仓库根目录");
        }
        if (baselineBranchOrSha == null || baselineBranchOrSha.isBlank() || baselineBranchOrSha.startsWith("-")) {
            throw new GitAnalysisException("INVALID_INPUT", "基准分支或 commit SHA 不能为空或非法");
        }

        Path root = workspace.root();
        String baselineSha;
        if (baselineBranchOrSha.matches("^[0-9a-f]{40}$")) {
            String verified = verifyCommitSha(root, baselineBranchOrSha);
            if (!baselineBranchOrSha.equals(verified)) {
                throw new GitAnalysisException("INVALID_INPUT", "基准 commit SHA 不存在或不是 commit 对象: " + baselineBranchOrSha);
            }
            baselineSha = verified;
        } else {
            try {
                baselineSha = boundary.resolveBaseline(baselineBranchOrSha);
            } catch (IOException e) {
                throw new GitAnalysisException("INVALID_INPUT", "无效或不存在的本地分支/引用: " + baselineBranchOrSha, e);
            }
        }

        String headSha = verifyCommitSha(root, "HEAD");

        // 1. Load Baseline (B), HEAD (H), and Index (I) entries
        Map<String, GitObj> baselineTree = parseLsTree(gitBytes(root, "ls-tree", "-r", "-z", baselineSha));
        Map<String, GitObj> headTree = baselineSha.equals(headSha)
                ? baselineTree
                : parseLsTree(gitBytes(root, "ls-tree", "-r", "-z", headSha));
        Map<String, GitObj> indexTree = parseLsFilesStage(gitBytes(root, "ls-files", "--stage", "-z"));

        // Collect Git rename hints from COMMITTED (B -> H) and STAGED (H -> I)
        Map<String, String> committedRenameNewToOld = baselineSha.equals(headSha)
                ? Map.of()
                : parseDiffRenames(gitBytes(root, "diff-tree", "-r", "-z", "-M", "--no-commit-id", baselineSha, headSha));
        Map<String, String> stagedRenameNewToOld =
                parseDiffRenames(gitBytes(root, "diff-index", "--cached", "-z", "-M", headSha));
        Map<String, String> gitHintNewToOld = chainRenameHints(committedRenameNewToOld, stagedRenameNewToOld);

        // Collect Git-ignored untracked paths/directories
        Set<String> gitIgnoredEntries = parseNullSeparatedPaths(
                gitBytes(root, "ls-files", "--others", "-i", "--exclude-standard", "--directory", "-z"));

        // 2. Walk worktree disk (W) with NOFOLLOW_LINKS
        Map<String, DiffFacts.SensitiveReason> sensitiveByPath = new TreeMap<>();
        Map<String, DiskEntry> diskEntries = new TreeMap<>();
        Map<String, String> worktreeManifest = new TreeMap<>();
        Map<String, String> worktreeTexts = new TreeMap<>();

        walkWorktree(root, baselineTree, headTree, indexTree, gitIgnoredEntries, sensitiveByPath, diskEntries);
        applyGitEolRules(root, diskEntries, baselineTree, indexTree);

        // Populate initial worktreeManifest and worktreeTexts from valid in-scope disk text entries
        for (Map.Entry<String, DiskEntry> entry : diskEntries.entrySet()) {
            String path = entry.getKey();
            DiskEntry de = entry.getValue();
            if (de.kind() == EntryKind.TEXT
                    && !isExcludedPathSegment(path)
                    && !gitIgnoredEntries.contains(path)
                    && TEXT_EXTENSIONS.matcher(path).matches()) {
                worktreeManifest.put(path, de.sha256());
                worktreeTexts.put(path, de.text());
            }
        }

        // 3. Evaluate 4-layer transitions and net baseline-to-worktree state across union of paths
        Set<String> allCandidatePaths = new TreeSet<>();
        allCandidatePaths.addAll(baselineTree.keySet());
        allCandidatePaths.addAll(headTree.keySet());
        allCandidatePaths.addAll(indexTree.keySet());
        allCandidatePaths.addAll(diskEntries.keySet());

        Map<String, BlobInfo> gitBlobCache = new HashMap<>();
        EnumMap<DiffFacts.Layer, List<String>> layerPaths = new EnumMap<>(DiffFacts.Layer.class);
        for (DiffFacts.Layer layer : DiffFacts.Layer.values()) {
            layerPaths.put(layer, new ArrayList<>());
        }

        List<DiffFacts.ChangeFact> finalizedChanges = new ArrayList<>();
        List<TextEndpoint> deletedCandidates = new ArrayList<>();
        List<TextEndpoint> addedCandidates = new ArrayList<>();
        Map<String, DiffFacts.SourceChunk> sourcesById = new LinkedHashMap<>();
        Map<String, String> baselineTexts = new TreeMap<>();

        for (String path : allCandidatePaths) {
            if (path.equals(".git") || path.startsWith(".git/")) {
                continue;
            }
            DiffFacts.SensitiveReason pathSens = DiffFacts.classifySensitivePath(path);
            if (pathSens != null) {
                sensitiveByPath.putIfAbsent(path, pathSens);
                worktreeManifest.remove(path);
                worktreeTexts.remove(path);
                continue;
            }
            if (sensitiveByPath.containsKey(path)) {
                worktreeManifest.remove(path);
                worktreeTexts.remove(path);
                continue;
            }

            GitObj baseObj = baselineTree.get(path);
            GitObj headObj = headTree.get(path);
            GitObj idxObj = indexTree.get(path);
            DiskEntry diskObj = diskEntries.get(path);

            // Inspect baseline blob if present to ensure secret baseline files never leak path or content!
            BlobInfo baseBlob = null;
            if (baseObj != null && baseObj.kindCategory() == GitModeKind.REGULAR) {
                baseBlob = loadGitBlob(root, baseObj.sha(), gitBlobCache);
                if (baseBlob.secretDetected()) {
                    sensitiveByPath.putIfAbsent(path, DiffFacts.SensitiveReason.SECRET_CONTENT);
                    worktreeManifest.remove(path);
                    worktreeTexts.remove(path);
                    continue;
                }
            }
            // Also check intermediate HEAD / index blobs if they differ from baseline & disk, so secrets in intermediate layers never leak paths
            if (headObj != null && headObj.kindCategory() == GitModeKind.REGULAR
                    && (baseObj == null || !headObj.sha().equals(baseObj.sha()))) {
                BlobInfo headBlob = loadGitBlob(root, headObj.sha(), gitBlobCache);
                if (headBlob.secretDetected()) {
                    sensitiveByPath.putIfAbsent(path, DiffFacts.SensitiveReason.SECRET_CONTENT);
                    worktreeManifest.remove(path);
                    worktreeTexts.remove(path);
                    continue;
                }
            }
            if (idxObj != null && idxObj.kindCategory() == GitModeKind.REGULAR && !idxObj.unmerged()
                    && (headObj == null || !idxObj.sha().equals(headObj.sha()))) {
                BlobInfo idxBlob = loadGitBlob(root, idxObj.sha(), gitBlobCache);
                if (idxBlob.secretDetected()) {
                    sensitiveByPath.putIfAbsent(path, DiffFacts.SensitiveReason.SECRET_CONTENT);
                    worktreeManifest.remove(path);
                    worktreeTexts.remove(path);
                    continue;
                }
            }

            EnumSet<DiffFacts.Layer> layers = EnumSet.noneOf(DiffFacts.Layer.class);
            if (!sameGitObj(baseObj, headObj)) {
                layers.add(DiffFacts.Layer.COMMITTED);
            }
            if (!sameGitObj(headObj, idxObj)) {
                layers.add(DiffFacts.Layer.STAGED);
            }
            if (idxObj != null) {
                if (!sameGitAndDisk(idxObj, diskObj)) {
                    layers.add(DiffFacts.Layer.UNSTAGED);
                }
            } else if (diskObj != null) {
                layers.add(DiffFacts.Layer.UNTRACKED);
            }

            if (layers.isEmpty()) {
                continue;
            }

            for (DiffFacts.Layer layer : layers) {
                layerPaths.get(layer).add(path);
            }

            // Net baseline-to-worktree comparison (B -> W)
            if (baseObj == null && diskObj == null) {
                // Added in intermediate layer (COMMITTED/STAGED) and deleted in worktree -> zero net change!
                finalizedChanges.add(DiffFacts.ChangeFact.of03(
                        path, DiffFacts.ChangeType.NO_NET_CHANGE, layers, null, null, List.of()));
                continue;
            }
            if (baseObj != null && diskObj != null && sameGitAndDisk(baseObj, diskObj)) {
                // Modified/deleted in intermediate layers then restored back to exact baseline state -> NO_NET_CHANGE!
                finalizedChanges.add(DiffFacts.ChangeFact.of03(
                        path, DiffFacts.ChangeType.NO_NET_CHANGE, layers, null, null, List.of()));
                continue;
            }

            // Check non-sensitive SKIPPED reasons (SYMLINK -> UNREADABLE -> EXCLUDED -> BINARY -> OVERSIZE -> non-TEXT EXCLUDED)
            DiffFacts.SkipReason skipReason = classifySkipReason(
                    path, baseObj, baseBlob, idxObj, diskObj, diskEntries, gitIgnoredEntries);
            if (skipReason != null) {
                worktreeManifest.remove(path);
                worktreeTexts.remove(path);
                finalizedChanges.add(DiffFacts.ChangeFact.of03(
                        path, DiffFacts.ChangeType.SKIPPED, layers, null, skipReason, List.of()));
                continue;
            }

            // At this point, existing endpoints (baseBlob and/or diskObj) are guaranteed readable UTF-8 text <= 256 KiB
            if (baseObj == null && diskObj != null) {
                addedCandidates.add(new TextEndpoint(path, List.copyOf(layers), diskObj.text(), diskObj.byteLength()));
            } else if (baseObj != null && diskObj == null) {
                Objects.requireNonNull(baseBlob, "baseBlob");
                baselineTexts.put(path, baseBlob.text());
                deletedCandidates.add(new TextEndpoint(path, List.copyOf(layers), baseBlob.text(), baseBlob.byteLength()));
            } else if (baseObj != null) {
                Objects.requireNonNull(baseBlob, "baseBlob");
                baselineTexts.put(path, baseBlob.text());
                int diffLine = DiffFacts.firstDifferingLine(baseBlob.text(), diskObj.text());
                DiffFacts.SourceChunk baseChunk = DiffFacts.buildSnippetChunk(
                        DiffFacts.SourceSide.BASELINE, path, baseBlob.text(), diffLine, baseBlob.byteLength());
                DiffFacts.SourceChunk workChunk = DiffFacts.buildSnippetChunk(
                        DiffFacts.SourceSide.WORKTREE, path, diskObj.text(), diffLine, diskObj.byteLength());
                sourcesById.putIfAbsent(baseChunk.sourceId(), baseChunk);
                sourcesById.putIfAbsent(workChunk.sourceId(), workChunk);
                finalizedChanges.add(DiffFacts.ChangeFact.of03(
                        path,
                        DiffFacts.ChangeType.MODIFIED,
                        layers,
                        null,
                        null,
                        List.of(baseChunk.sourceId(), workChunk.sourceId())));
            }
        }

        // 4. Pair RENAMED candidates deterministically; degrade unmatched items safely to DELETED + ADDED
        pairRenamesAndEmitRemaining(
                deletedCandidates, addedCandidates, gitHintNewToOld, finalizedChanges, sourcesById);

        finalizedChanges.sort(DiffFacts.CHANGE_ORDER);

        // 5. Run 1-hop static Java ImpactGraph over active net changes
        ImpactGraph.AnalysisResult impactResult =
                ImpactGraph.analyze(finalizedChanges, baselineTexts, worktreeTexts);
        for (DiffFacts.SourceChunk chunk : impactResult.impactSources()) {
            sourcesById.putIfAbsent(chunk.sourceId(), chunk);
        }

        // 6. Aggregate local-only sensitive exclusion counts by reason (ZERO paths/contents emitted!)
        Map<String, Integer> sensitiveCounts = new TreeMap<>();
        for (DiffFacts.SensitiveReason reason : sensitiveByPath.values()) {
            sensitiveCounts.merge(reason.name(), 1, Integer::sum);
        }

        String snapshotId = ContentHashes.manifest(worktreeManifest);
        return new ChangeSet(
                baselineSha,
                headSha,
                snapshotId,
                worktreeManifest,
                finalizedChanges,
                impactResult.impacts(),
                List.copyOf(sourcesById.values()),
                sensitiveCounts,
                layerPaths,
                impactResult.configClues());
    }

    private record TextEndpoint(String path, List<DiffFacts.Layer> layers, String text, int byteLength) {
    }

    private record RenameCandidate(int delIdx, int addIdx, double score, String oldPath, String newPath) {
    }

    private static void pairRenamesAndEmitRemaining(
            List<TextEndpoint> deleted,
            List<TextEndpoint> added,
            Map<String, String> gitHintNewToOld,
            List<DiffFacts.ChangeFact> outChanges,
            Map<String, DiffFacts.SourceChunk> sourcesById) {
        deleted.sort(Comparator.comparing(TextEndpoint::path));
        added.sort(Comparator.comparing(TextEndpoint::path));

        List<RenameCandidate> candidates = new ArrayList<>();
        for (int di = 0; di < deleted.size(); di++) {
            TextEndpoint d = deleted.get(di);
            for (int ai = 0; ai < added.size(); ai++) {
                TextEndpoint a = added.get(ai);
                if (!sameExtension(d.path(), a.path())) {
                    continue;
                }
                double sim = computeTextSimilarity(d.text(), a.text());
                boolean gitHinted = d.path().equals(gitHintNewToOld.get(a.path()));
                double effectiveScore = (gitHinted && sim >= GIT_HINT_MIN_SIMILARITY) ? sim + 0.50 : sim;
                if (effectiveScore >= RENAME_SIMILARITY_THRESHOLD) {
                    candidates.add(new RenameCandidate(di, ai, effectiveScore, d.path(), a.path()));
                }
            }
        }

        candidates.sort(Comparator
                .comparingDouble(RenameCandidate::score).reversed()
                .thenComparing(RenameCandidate::oldPath)
                .thenComparing(RenameCandidate::newPath));

        boolean[] usedDel = new boolean[deleted.size()];
        boolean[] usedAdd = new boolean[added.size()];

        for (RenameCandidate rc : candidates) {
            if (usedDel[rc.delIdx()] || usedAdd[rc.addIdx()]) {
                continue;
            }
            usedDel[rc.delIdx()] = true;
            usedAdd[rc.addIdx()] = true;

            TextEndpoint d = deleted.get(rc.delIdx());
            TextEndpoint a = added.get(rc.addIdx());
            EnumSet<DiffFacts.Layer> combined = EnumSet.noneOf(DiffFacts.Layer.class);
            combined.addAll(d.layers());
            combined.addAll(a.layers());

            int diffLine = DiffFacts.firstDifferingLine(d.text(), a.text());
            DiffFacts.SourceChunk baseChunk = DiffFacts.buildSnippetChunk(
                    DiffFacts.SourceSide.BASELINE, d.path(), d.text(), diffLine, d.byteLength());
            DiffFacts.SourceChunk workChunk = DiffFacts.buildSnippetChunk(
                    DiffFacts.SourceSide.WORKTREE, a.path(), a.text(), diffLine, a.byteLength());
            sourcesById.putIfAbsent(baseChunk.sourceId(), baseChunk);
            sourcesById.putIfAbsent(workChunk.sourceId(), workChunk);

            outChanges.add(DiffFacts.ChangeFact.of03(
                    a.path(),
                    DiffFacts.ChangeType.RENAMED,
                    combined,
                    d.path(),
                    null,
                    List.of(baseChunk.sourceId(), workChunk.sourceId())));
        }

        // Emit all unpaired deletions and additions safely (zero lost files!)
        for (int di = 0; di < deleted.size(); di++) {
            if (!usedDel[di]) {
                TextEndpoint d = deleted.get(di);
                DiffFacts.SourceChunk baseChunk = DiffFacts.buildSnippetChunk(
                        DiffFacts.SourceSide.BASELINE, d.path(), d.text(), 1, d.byteLength());
                sourcesById.putIfAbsent(baseChunk.sourceId(), baseChunk);
                outChanges.add(DiffFacts.ChangeFact.of03(
                        d.path(),
                        DiffFacts.ChangeType.DELETED,
                        d.layers(),
                        null,
                        null,
                        List.of(baseChunk.sourceId())));
            }
        }
        for (int ai = 0; ai < added.size(); ai++) {
            if (!usedAdd[ai]) {
                TextEndpoint a = added.get(ai);
                DiffFacts.SourceChunk workChunk = DiffFacts.buildSnippetChunk(
                        DiffFacts.SourceSide.WORKTREE, a.path(), a.text(), 1, a.byteLength());
                sourcesById.putIfAbsent(workChunk.sourceId(), workChunk);
                outChanges.add(DiffFacts.ChangeFact.of03(
                        a.path(),
                        DiffFacts.ChangeType.ADDED,
                        a.layers(),
                        null,
                        null,
                        List.of(workChunk.sourceId())));
            }
        }
    }

    private static boolean sameExtension(String p1, String p2) {
        return extensionOf(p1).equalsIgnoreCase(extensionOf(p2));
    }

    private static String extensionOf(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1);
    }

    static double computeTextSimilarity(String a, String b) {
        if (a.equals(b)) {
            return 1.0;
        }
        if (a.isBlank() || b.isBlank()) {
            return 0.0;
        }
        List<String> linesA = nonBlankTrimmedLines(a);
        List<String> linesB = nonBlankTrimmedLines(b);
        double lineDice = multisetDice(linesA, linesB);

        List<String> tokensA = wordTokens(a);
        List<String> tokensB = wordTokens(b);
        double tokenDice = multisetDice(tokensA, tokensB);
        return 0.5 * lineDice + 0.5 * tokenDice;
    }

    private static List<String> nonBlankTrimmedLines(String text) {
        List<String> out = new ArrayList<>();
        for (String line : DiffFacts.splitLinesPreservingOrder(text)) {
            String trimmed = line.strip();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static List<String> wordTokens(String text) {
        List<String> out = new ArrayList<>();
        int i = 0;
        int len = text.length();
        while (i < len) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '_') {
                int start = i;
                i++;
                while (i < len && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '_')) {
                    i++;
                }
                out.add(text.substring(start, i));
            } else {
                i++;
            }
        }
        return out;
    }

    private static double multisetDice(List<String> listA, List<String> listB) {
        if (listA.isEmpty() || listB.isEmpty()) {
            return 0.0;
        }
        Map<String, Integer> counts = new HashMap<>();
        for (String item : listA) {
            counts.merge(item, 1, Integer::sum);
        }
        int common = 0;
        for (String item : listB) {
            Integer c = counts.get(item);
            if (c != null && c > 0) {
                common++;
                counts.put(item, c - 1);
            }
        }
        return (2.0 * common) / (listA.size() + listB.size());
    }

    private static DiffFacts.SkipReason classifySkipReason(
            String path,
            GitObj baseObj,
            BlobInfo baseBlob,
            GitObj idxObj,
            DiskEntry diskObj,
            Map<String, DiskEntry> allDiskEntries,
            Set<String> gitIgnoredEntries) {
        if ((diskObj != null && diskObj.kind() == EntryKind.SYMLINK)
                || (baseObj != null && baseObj.kindCategory() == GitModeKind.SYMLINK)
                || hasSymlinkAncestor(path, allDiskEntries)) {
            return DiffFacts.SkipReason.SYMLINK;
        }
        if (diskObj != null && diskObj.kind() == EntryKind.UNREADABLE) {
            return DiffFacts.SkipReason.UNREADABLE;
        }
        if ((diskObj != null && diskObj.kind() == EntryKind.EXCLUDED_DIR)
                || isExcludedPathSegment(path)
                || (baseObj == null && idxObj == null && isGitIgnored(path, gitIgnoredEntries))
                || (baseObj != null && baseObj.kindCategory() == GitModeKind.GITLINK)) {
            return DiffFacts.SkipReason.EXCLUDED;
        }
        if ((diskObj != null && diskObj.kind() == EntryKind.BINARY)
                || (baseBlob != null && baseBlob.kind() == EntryKind.BINARY)) {
            return DiffFacts.SkipReason.BINARY;
        }
        if ((diskObj != null && diskObj.kind() == EntryKind.OVERSIZE)
                || (baseBlob != null && baseBlob.kind() == EntryKind.OVERSIZE)) {
            return DiffFacts.SkipReason.OVERSIZE;
        }
        if (!TEXT_EXTENSIONS.matcher(path).matches()) {
            return DiffFacts.SkipReason.EXCLUDED;
        }
        return null;
    }

    private static boolean hasSymlinkAncestor(String path, Map<String, DiskEntry> allDiskEntries) {
        int slash = path.indexOf('/');
        while (slash > 0) {
            String prefix = path.substring(0, slash);
            DiskEntry ancestor = allDiskEntries.get(prefix);
            if (ancestor != null && ancestor.kind() == EntryKind.SYMLINK) {
                return true;
            }
            slash = path.indexOf('/', slash + 1);
        }
        return false;
    }

    private static boolean isGitIgnored(String path, Set<String> gitIgnoredEntries) {
        if (gitIgnoredEntries.contains(path)) {
            return true;
        }
        int slash = path.indexOf('/');
        while (slash > 0) {
            if (gitIgnoredEntries.contains(path.substring(0, slash))) {
                return true;
            }
            slash = path.indexOf('/', slash + 1);
        }
        return false;
    }

    private static boolean isExcludedPathSegment(String relativePath) {
        for (String seg : relativePath.split("/")) {
            if (isExcludedDirOrFileSegment(seg)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isExcludedDirOrFileSegment(String segment) {
        String lower = segment.toLowerCase(Locale.ROOT);
        return lower.startsWith(".") || IGNORED_DIRS.contains(lower);
    }

    private static Workspace openValidatedRepositoryWorkspace(Path repository) throws GitAnalysisException {
        if (repository == null) {
            throw new GitAnalysisException("INVALID_INPUT", "仓库路径不能为空");
        }
        if (Files.isSymbolicLink(repository)) {
            throw new GitAnalysisException("PATH_OUTSIDE_PROJECT", "拒绝符号链接作为仓库根目录");
        }
        if (!Files.exists(repository, LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(repository, LinkOption.NOFOLLOW_LINKS)) {
            throw new GitAnalysisException("INVALID_INPUT", "仓库目录不存在或不是目录");
        }
        try {
            if (Files.readAttributes(repository, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther()) {
                throw new GitAnalysisException("PATH_OUTSIDE_PROJECT", "拒绝目录连接点作为仓库根目录");
            }
            return new Workspace(repository);
        } catch (GitAnalysisException e) {
            throw e;
        } catch (IOException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage();
            if (msg.contains("PATH_OUTSIDE_PROJECT") || msg.contains("链接")) {
                throw new GitAnalysisException("PATH_OUTSIDE_PROJECT", msg, e);
            }
            throw new GitAnalysisException("INVALID_INPUT", msg, e);
        }
    }

    // ---- Worktree Disk Traversal (NOFOLLOW_LINKS) ----

    private enum EntryKind {
        TEXT,
        BINARY,
        OVERSIZE,
        SYMLINK,
        UNREADABLE,
        EXCLUDED_DIR
    }

    private record DiskEntry(
            String path,
            EntryKind kind,
            String gitBlobSha1,
            String sha256,
            String text,
            int byteLength) {

        static DiskEntry symlink(String path, String linkBlobSha1) {
            return new DiskEntry(path, EntryKind.SYMLINK, linkBlobSha1, null, null, 0);
        }

        static DiskEntry unreadable(String path) {
            return new DiskEntry(path, EntryKind.UNREADABLE, null, null, null, 0);
        }

        static DiskEntry excludedDir(String path) {
            return new DiskEntry(path, EntryKind.EXCLUDED_DIR, null, null, null, 0);
        }

        static DiskEntry binary(String path, String gitBlobSha1, int len) {
            return new DiskEntry(path, EntryKind.BINARY, gitBlobSha1, null, null, len);
        }

        static DiskEntry oversize(String path, String gitBlobSha1, int cappedLen) {
            return new DiskEntry(path, EntryKind.OVERSIZE, gitBlobSha1, null, null, cappedLen);
        }

        static DiskEntry text(String path, String gitBlobSha1, String sha256, String text, int byteLen) {
            return new DiskEntry(path, EntryKind.TEXT, gitBlobSha1, sha256, text, byteLen);
        }
    }

    private static void walkWorktree(
            Path root,
            Map<String, GitObj> baselineTree,
            Map<String, GitObj> headTree,
            Map<String, GitObj> indexTree,
            Set<String> gitIgnoredEntries,
            Map<String, DiffFacts.SensitiveReason> sensitiveByPath,
            Map<String, DiskEntry> diskEntries) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (dir.equals(root)) {
                    return FileVisitResult.CONTINUE;
                }
                String seg = dir.getFileName().toString();
                if (".git".equals(seg)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                String rel = normalizeRel(root, dir);
                DiffFacts.SensitiveReason sens = DiffFacts.classifySensitivePath(rel);
                if (sens != null) {
                    sensitiveByPath.putIfAbsent(rel, sens);
                    return FileVisitResult.SKIP_SUBTREE;
                }
                if (isLink(dir, attrs)) {
                    diskEntries.put(rel, DiskEntry.symlink(rel, computeSymlinkBlobSha1(dir)));
                    return FileVisitResult.SKIP_SUBTREE;
                }
                if (!hasReadablePermission(dir)) {
                    diskEntries.put(rel, DiskEntry.unreadable(rel));
                    return FileVisitResult.SKIP_SUBTREE;
                }
                boolean excludedOrIgnored = isExcludedDirOrFileSegment(seg) || gitIgnoredEntries.contains(rel);
                if (excludedOrIgnored
                        && !hasTrackedDescendant(baselineTree, rel)
                        && !hasTrackedDescendant(headTree, rel)
                        && !hasTrackedDescendant(indexTree, rel)) {
                    diskEntries.put(rel, DiskEntry.excludedDir(rel));
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                String rel = normalizeRel(root, file);
                if (rel.equals(".git") || rel.startsWith(".git/")) {
                    return FileVisitResult.CONTINUE;
                }
                DiffFacts.SensitiveReason sens = DiffFacts.classifySensitivePath(rel);
                if (sens != null) {
                    sensitiveByPath.putIfAbsent(rel, sens);
                    return FileVisitResult.CONTINUE;
                }
                if (isLink(file, attrs)) {
                    diskEntries.put(rel, DiskEntry.symlink(rel, computeSymlinkBlobSha1(file)));
                    return FileVisitResult.CONTINUE;
                }
                if (!attrs.isRegularFile() || !hasReadablePermission(file)) {
                    diskEntries.put(rel, DiskEntry.unreadable(rel));
                    return FileVisitResult.CONTINUE;
                }
                inspectRegularDiskFile(file, rel, attrs.size(), sensitiveByPath, diskEntries);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                if (file.equals(root)) {
                    return FileVisitResult.TERMINATE;
                }
                String rel = normalizeRel(root, file);
                if (!rel.equals(".git") && !rel.startsWith(".git/")) {
                    DiffFacts.SensitiveReason sens = DiffFacts.classifySensitivePath(rel);
                    if (sens != null) {
                        sensitiveByPath.putIfAbsent(rel, sens);
                    } else if (Files.isSymbolicLink(file)) {
                        diskEntries.put(rel, DiskEntry.symlink(rel, computeSymlinkBlobSha1(file)));
                    } else {
                        diskEntries.put(rel, DiskEntry.unreadable(rel));
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void inspectRegularDiskFile(
            Path file,
            String rel,
            long reportedSize,
            Map<String, DiffFacts.SensitiveReason> sensitiveByPath,
            Map<String, DiskEntry> diskEntries) {
        try {
            long actualSize = Files.size(file);
            if (actualSize > Workspace.FILE_LIMIT) {
                // Stream file once to check first 8192 bytes for NUL binary marker and compute exact Git blob SHA-1
                MessageDigest sha1 = sha1Digest();
                byte[] header = ("blob " + actualSize + "\0").getBytes(StandardCharsets.US_ASCII);
                sha1.update(header);
                boolean binary = false;
                int inspected = 0;
                byte[] buf = new byte[BINARY_SNIFF_BYTES];
                long totalRead = 0;
                try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        totalRead += n;
                        sha1.update(buf, 0, n);
                        if (!binary && inspected < BINARY_SNIFF_BYTES) {
                            int limit = Math.min(n, BINARY_SNIFF_BYTES - inspected);
                            for (int i = 0; i < limit; i++) {
                                if (buf[i] == 0) {
                                    binary = true;
                                    break;
                                }
                            }
                            inspected += limit;
                        }
                    }
                }
                String blobSha1 = totalRead == actualSize
                        ? HexFormat.of().formatHex(sha1.digest())
                        : null;
                int capped = (int) Math.min(Integer.MAX_VALUE, actualSize);
                diskEntries.put(rel, binary
                        ? DiskEntry.binary(rel, blobSha1, capped)
                        : DiskEntry.oversize(rel, blobSha1, capped));
                return;
            }

            byte[] rawBytes;
            try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                rawBytes = in.readAllBytes();
            }
            if (rawBytes.length > Workspace.FILE_LIMIT) {
                String blobSha1 = computeGitBlobSha1(rawBytes);
                boolean binary = containsNullByte(rawBytes, Math.min(rawBytes.length, BINARY_SNIFF_BYTES));
                diskEntries.put(rel, binary
                        ? DiskEntry.binary(rel, blobSha1, rawBytes.length)
                        : DiskEntry.oversize(rel, blobSha1, rawBytes.length));
                return;
            }

            String blobSha1 = computeGitBlobSha1(rawBytes);
            if (containsNullByte(rawBytes, rawBytes.length)) {
                diskEntries.put(rel, DiskEntry.binary(rel, blobSha1, rawBytes.length));
                return;
            }
            String text = decodeStrictUtf8OrNull(rawBytes);
            if (text == null) {
                diskEntries.put(rel, DiskEntry.binary(rel, blobSha1, rawBytes.length));
                return;
            }
            if (containsSecretContent(text)) {
                sensitiveByPath.putIfAbsent(rel, DiffFacts.SensitiveReason.SECRET_CONTENT);
                return;
            }
            String sha256 = ContentHashes.sha256(rawBytes);
            diskEntries.put(rel, DiskEntry.text(rel, blobSha1, sha256, text, rawBytes.length));
        } catch (IOException e) {
            diskEntries.put(rel, DiskEntry.unreadable(rel));
        }
    }

    private static boolean hasReadablePermission(Path path) {
        if (!Files.isReadable(path)) {
            return false;
        }
        try {
            PosixFileAttributeView view = Files.getFileAttributeView(
                    path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view != null) {
                Set<PosixFilePermission> perms = view.readAttributes().permissions();
                if (!perms.contains(PosixFilePermission.OWNER_READ)
                        && !perms.contains(PosixFilePermission.GROUP_READ)
                        && !perms.contains(PosixFilePermission.OTHERS_READ)) {
                    return false;
                }
            }
        } catch (IOException ignored) {
            return false;
        }
        return true;
    }

    private static boolean isLink(Path p, BasicFileAttributes attrs) {
        return Files.isSymbolicLink(p) || (attrs != null && (attrs.isSymbolicLink() || attrs.isOther()));
    }

    private static String computeSymlinkBlobSha1(Path link) {
        try {
            if (Files.isSymbolicLink(link)) {
                String target = Files.readSymbolicLink(link).toString().replace('\\', '/');
                return computeGitBlobSha1(target.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException ignored) {
            // Fall back to null (treated as changed against tracked index if any)
        }
        return null;
    }

    private static boolean hasTrackedDescendant(Map<String, GitObj> tree, String dirPrefix) {
        if (tree.isEmpty()) {
            return false;
        }
        String prefixWithSlash = dirPrefix + "/";
        if ( tree instanceof TreeMap<String, GitObj> sorted ) {
            String ceiling = sorted.ceilingKey(prefixWithSlash);
            return ceiling != null && ceiling.startsWith(prefixWithSlash);
        }
        for (String key : tree.keySet()) {
            if (key.startsWith(prefixWithSlash)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeRel(Path root, Path child) {
        return ContentHashes.relativePath(root.relativize(child).toString().replace('\\', '/'));
    }

    // ---- Git Object & Blob Inspection ----

    private enum GitModeKind {
        REGULAR,
        SYMLINK,
        GITLINK
    }

    private record GitObj(String mode, String sha, String path, boolean unmerged) {
        GitModeKind kindCategory() {
            if ("120000".equals(mode)) {
                return GitModeKind.SYMLINK;
            }
            if ("160000".equals(mode)) {
                return GitModeKind.GITLINK;
            }
            return GitModeKind.REGULAR;
        }
    }

    private record BlobInfo(EntryKind kind, String text, int byteLength, boolean secretDetected) {
    }

    private static boolean sameGitObj(GitObj a, GitObj b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null || a.unmerged() || b.unmerged()) {
            return false;
        }
        return a.kindCategory() == b.kindCategory() && a.sha().equals(b.sha());
    }

    /**
     * Compare the clean Git blob, but keep the bytes, SHA-256 manifest and evidence as read.
     * Let Git resolve attributes (including nested .gitattributes) without invoking clean filters.
     * Query only regular CRLF candidates, with literal pathspecs and bounded command lines.
     */
    private static void applyGitEolRules(Path root, Map<String, DiskEntry> disk,
                                         Map<String, GitObj> baseline, Map<String, GitObj> index)
            throws IOException, InterruptedException {
        List<String> paths = disk.values().stream()
                .filter(d -> d.kind() == EntryKind.TEXT && d.text().contains("\r\n"))
                .map(DiskEntry::path)
                .filter(p -> baseline.containsKey(p) || index.containsKey(p))
                .toList();
        if (paths.isEmpty()) {
            return;
        }
        String config = new String(gitBytes(root, "config", "--default", "false", "--get", "core.autocrlf"),
                StandardCharsets.UTF_8).strip().toLowerCase(Locale.ROOT);
        boolean autoCrlf = Set.of("", "true", "yes", "on", "1", "input").contains(config);
        int next = 0;
        while (next < paths.size()) {
            List<String> args = new ArrayList<>(List.of("--literal-pathspecs", "ls-files", "--eol",
                    "-z", "--cached", "--others", "--exclude-standard", "--"));
            int length = 0;
            do {
                String path = paths.get(next++);
                args.add(path);
                length += path.length() + 3;
            } while (next < paths.size() && length + paths.get(next).length() < 16000);
            for (String record : splitNullRecords(gitBytes(root, args.toArray(String[]::new)))) {
                int tab = record.indexOf('\t');
                if (tab < 0) {
                    throw new GitAnalysisException("INVALID_INPUT", "无法读取 Git 换行属性");
                }
                String path = record.substring(tab + 1);
                DiskEntry entry = disk.get(path);
                if (entry == null || entry.kind() != EntryKind.TEXT) {
                    continue;
                }
                // Format: i/<index> w/<worktree> attr/<effective attributes> TAB path.
                String[] info = record.substring(0, tab).strip().split("\\s+", 3);
                if (info.length != 3 || !info[2].startsWith("attr/")) {
                    throw new GitAnalysisException("INVALID_INPUT", "Git 换行属性格式不受支持");
                }
                String attr = info[2].substring("attr/".length());
                if (attr.equals("-text") || (attr.isEmpty() && !autoCrlf)) {
                    continue;
                }
                // Auto conversion preserves binary-like data and blobs already indexed with CRLF.
                boolean auto = attr.isEmpty() || attr.startsWith("text=auto");
                if (auto && (info[1].equals("w/-text") || info[0].equals("i/crlf") || info[0].equals("i/mixed"))) {
                    continue;
                }
                byte[] clean = entry.text().replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8);
                disk.put(path, DiskEntry.text(path, computeGitBlobSha1(clean), entry.sha256(),
                        entry.text(), entry.byteLength()));
            }
        }
    }

    private static boolean sameGitAndDisk(GitObj git, DiskEntry disk) {
        if (git == null || disk == null || git.unmerged()) {
            return false;
        }
        if (disk.kind() == EntryKind.UNREADABLE || disk.kind() == EntryKind.EXCLUDED_DIR) {
            return false;
        }
        if (git.kindCategory() == GitModeKind.SYMLINK) {
            return disk.kind() == EntryKind.SYMLINK
                    && disk.gitBlobSha1() != null
                    && git.sha().equals(disk.gitBlobSha1());
        }
        if (git.kindCategory() == GitModeKind.GITLINK) {
            return false;
        }
        if (disk.kind() == EntryKind.SYMLINK) {
            return false;
        }
        return disk.gitBlobSha1() != null && git.sha().equals(disk.gitBlobSha1());
    }

    private static BlobInfo loadGitBlob(Path root, String objectSha, Map<String, BlobInfo> cache)
            throws IOException, InterruptedException {
        BlobInfo cached = cache.get(objectSha);
        if (cached != null) {
            return cached;
        }
        String sizeText = new String(gitBytes(root, "cat-file", "-s", objectSha), StandardCharsets.UTF_8).strip();
        long size;
        try {
            size = Long.parseLong(sizeText);
        } catch (NumberFormatException e) {
            throw new GitAnalysisException("INVALID_INPUT", "无法读取 Git 对象大小: " + objectSha, e);
        }
        BlobInfo info;
        if (size > Workspace.FILE_LIMIT) {
            byte[] prefix = gitPrefixBytes(root, BINARY_SNIFF_BYTES, "cat-file", "blob", objectSha);
            boolean binary = containsNullByte(prefix, prefix.length);
            int capped = (int) Math.min(Integer.MAX_VALUE, size);
            info = new BlobInfo(binary ? EntryKind.BINARY : EntryKind.OVERSIZE, null, capped, false);
        } else {
            byte[] raw = gitBytes(root, "cat-file", "blob", objectSha);
            if (containsNullByte(raw, raw.length)) {
                info = new BlobInfo(EntryKind.BINARY, null, raw.length, false);
            } else {
                String text = decodeStrictUtf8OrNull(raw);
                if (text == null) {
                    info = new BlobInfo(EntryKind.BINARY, null, raw.length, false);
                } else if (containsSecretContent(text)) {
                    info = new BlobInfo(EntryKind.TEXT, null, raw.length, true);
                } else {
                    info = new BlobInfo(EntryKind.TEXT, text, raw.length, false);
                }
            }
        }
        cache.put(objectSha, info);
        return info;
    }

    static boolean containsSecretContent(String text) {
        return SECRET_CONTENT_PATTERN.matcher(text).find();
    }

    private static boolean containsNullByte(byte[] bytes, int limit) {
        int end = Math.min(bytes.length, limit);
        for (int i = 0; i < end; i++) {
            if (bytes[i] == 0) {
                return true;
            }
        }
        return false;
    }

    private static String decodeStrictUtf8OrNull(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    static String computeGitBlobSha1(byte[] rawBytes) {
        MessageDigest sha1 = sha1Digest();
        byte[] header = ("blob " + rawBytes.length + "\0").getBytes(StandardCharsets.US_ASCII);
        sha1.update(header);
        sha1.update(rawBytes);
        return HexFormat.of().formatHex(sha1.digest());
    }

    private static MessageDigest sha1Digest() {
        try {
            return MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Git CLI Parsers & Process Execution ----

    private static Map<String, GitObj> parseLsTree(byte[] raw) {
        Map<String, GitObj> out = new TreeMap<>();
        for (String rec : splitNullRecords(raw)) {
            int tab = rec.indexOf('\t');
            if (tab <= 0) {
                continue;
            }
            String meta = rec.substring(0, tab);
            String path = rec.substring(tab + 1).replace('\\', '/');
            String[] parts = meta.split(" ");
            if (parts.length >= 3) {
                out.put(path, new GitObj(parts[0], parts[2], path, false));
            }
        }
        return out;
    }

    private static Map<String, GitObj> parseLsFilesStage(byte[] raw) {
        Map<String, GitObj> out = new TreeMap<>();
        for (String rec : splitNullRecords(raw)) {
            int tab = rec.indexOf('\t');
            if (tab <= 0) {
                continue;
            }
            String meta = rec.substring(0, tab);
            String path = rec.substring(tab + 1).replace('\\', '/');
            String[] parts = meta.split("\\s+");
            if (parts.length >= 3) {
                boolean unmerged = !"0".equals(parts[2]);
                GitObj existing = out.get(path);
                if (existing == null || unmerged) {
                    out.put(path, new GitObj(parts[0], parts[1], path, unmerged));
                }
            }
        }
        return out;
    }

    private static Map<String, String> parseDiffRenames(byte[] raw) {
        Map<String, String> newToOld = new HashMap<>();
        List<String> tokens = splitNullRecords(raw);
        int i = 0;
        while (i < tokens.size()) {
            String meta = tokens.get(i++);
            if (!meta.startsWith(":") || i >= tokens.size()) {
                continue;
            }
            String[] parts = meta.split(" ");
            String status = parts[parts.length - 1];
            String firstPath = tokens.get(i++).replace('\\', '/');
            if (status.startsWith("R") || status.startsWith("C")) {
                if (i < tokens.size()) {
                    String secondPath = tokens.get(i++).replace('\\', '/');
                    if (status.startsWith("R")) {
                        newToOld.put(secondPath, firstPath);
                    }
                }
            }
        }
        return newToOld;
    }

    private static Map<String, String> chainRenameHints(
            Map<String, String> committedNewToOld,
            Map<String, String> stagedNewToOld) {
        Map<String, String> combined = new HashMap<>(committedNewToOld);
        for (Map.Entry<String, String> entry : stagedNewToOld.entrySet()) {
            String newPath = entry.getKey();
            String midPath = entry.getValue();
            String origin = committedNewToOld.getOrDefault(midPath, midPath);
            combined.remove(midPath);
            combined.put(newPath, origin);
        }
        return combined;
    }

    private static Set<String> parseNullSeparatedPaths(byte[] raw) {
        Set<String> out = new HashSet<>();
        for (String rec : splitNullRecords(raw)) {
            String norm = rec.replace('\\', '/');
            while (norm.endsWith("/")) {
                norm = norm.substring(0, norm.length() - 1);
            }
            if (!norm.isEmpty()) {
                out.add(norm);
            }
        }
        return out;
    }

    private static List<String> splitNullRecords(byte[] raw) {
        if (raw.length == 0) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < raw.length; i++) {
            if (raw[i] == 0) {
                out.add(new String(raw, start, i - start, StandardCharsets.UTF_8));
                start = i + 1;
            }
        }
        if (start < raw.length) {
            out.add(new String(raw, start, raw.length - start, StandardCharsets.UTF_8));
        }
        return out;
    }

    private static String verifyCommitSha(Path root, String rev) throws IOException, InterruptedException {
        String out = new String(
                gitBytes(root, "rev-parse", "--verify", "--end-of-options", rev + "^{commit}"),
                StandardCharsets.UTF_8).strip();
        if (!out.matches("^[0-9a-f]{40}$")) {
            throw new GitAnalysisException("INVALID_INPUT", "无法解析有效 commit SHA: " + rev);
        }
        return out;
    }

    private static byte[] gitBytes(Path root, String... args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.add("--no-optional-locks");
        cmd.add("-c");
        cmd.add("core.quotepath=false");
        cmd.add("-C");
        cmd.add(root.toString());
        cmd.addAll(List.of(args));

        ProcessBuilder pb = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.environment().keySet().removeIf(k -> k.startsWith("GIT_") || k.startsWith("DEV_CHECK_"));
        pb.environment().put("LC_ALL", "C");
        Process proc = pb.start();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Thread reader = Thread.startVirtualThread(() -> {
            try (InputStream in = proc.getInputStream()) {
                in.transferTo(buffer);
            } catch (IOException ignored) {
                // Process closed on timeout or exit
            }
        });
        try {
            if (!proc.waitFor(10, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                throw new GitAnalysisException("INVALID_INPUT", "Git 命令执行超时");
            }
            reader.join(3000);
            if (proc.exitValue() != 0) {
                throw new GitAnalysisException("INVALID_INPUT", "Git 命令失败 (" + args[0] + ")");
            }
            return buffer.toByteArray();
        } finally {
            if (proc.isAlive()) {
                proc.destroyForcibly();
            }
        }
    }

    private static byte[] gitPrefixBytes(Path root, int maxBytes, String... args)
            throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.add("--no-optional-locks");
        cmd.add("-c");
        cmd.add("core.quotepath=false");
        cmd.add("-C");
        cmd.add(root.toString());
        cmd.addAll(List.of(args));

        ProcessBuilder pb = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.environment().keySet().removeIf(k -> k.startsWith("GIT_") || k.startsWith("DEV_CHECK_"));
        pb.environment().put("LC_ALL", "C");
        Process proc = pb.start();
        try (InputStream in = proc.getInputStream()) {
            byte[] prefix = in.readNBytes(maxBytes);
            proc.destroyForcibly();
            proc.waitFor(3, TimeUnit.SECONDS);
            return prefix;
        } finally {
            if (proc.isAlive()) {
                proc.destroyForcibly();
            }
        }
    }
}
