package edu.devcheck.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitFactsTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path FIXTURES_GIT_DIR = Path.of("../fixtures/git").normalize();

    @TempDir
    Path tempDir;

    private Path initSmallRepo(boolean autoCrlf) throws Exception {
        Path root = Files.createDirectory(tempDir.resolve("small project"));
        execGit(root, "init", "-b", "main");
        execGit(root, "config", "core.autocrlf", Boolean.toString(autoCrlf));
        execGit(root, "config", "commit.gpgsign", "false");
        Files.writeString(root.resolve("pom.xml"), "<project><artifactId>test</artifactId></project>\n");
        execGit(root, "add", ".");
        execGit(root, "commit", "-m", "single module");
        return root;
    }

    @Test
    void cleanCheckoutAndRealEditRespectGitEolRules() throws Exception {
        Path root = initSmallRepo(true);
        Path file = root.resolve("Item.java");
        Files.writeString(file, "class Item {\n}\n");
        execGit(root, "add", ".");
        execGit(root, "commit", "-m", "source");
        Files.writeString(file, "class Item {\r\n}\r\n");
        execGit(root, "add", "--renormalize", ".");
        execGit(root, "diff", "--exit-code", "HEAD");
        GitAnalyzer analyzer = new GitAnalyzer();
        assertTrue(analyzer.compareToWorktree(root, "main").changes().isEmpty(),
                "A clean CRLF checkout must not invent unstaged changes");

        Files.writeString(file, "class Item {\r\n    int count;\r\n}\r\n");
        var changed = analyzer.compareToWorktree(root, "main").activeNetChanges();
        assertEquals(1, changed.size());
        assertEquals(List.of(DiffFacts.Layer.UNSTAGED), changed.getFirst().layers());
        execGit(root, "add", "Item.java");
        assertEquals(List.of(DiffFacts.Layer.STAGED),
                analyzer.compareToWorktree(root, "main").activeNetChanges().getFirst().layers());
        Files.writeString(file, "class Item {\r\n}\r\n");
        var restored = analyzer.compareToWorktree(root, "main").changes().getFirst();
        assertEquals(DiffFacts.ChangeType.NO_NET_CHANGE, restored.type());
        assertEquals(List.of(DiffFacts.Layer.STAGED, DiffFacts.Layer.UNSTAGED), restored.layers());
    }

    @Test
    void attributesOverrideAutoCrlfInBothDirections() throws Exception {
        Path root = initSmallRepo(false);
        Files.writeString(root.resolve(".gitattributes"), "*.java text eol=crlf\n*.txt -text\n");
        Files.writeString(root.resolve("Normalize.java"), "class Normalize {}\n");
        Files.writeString(root.resolve("Raw.txt"), "literal\n");
        execGit(root, "add", ".");
        execGit(root, "commit", "-m", "attributes");
        Files.writeString(root.resolve("Normalize.java"), "class Normalize {}\r\n");
        Files.writeString(root.resolve("Raw.txt"), "literal\r\n");
        var analyzer = new GitAnalyzer();
        for (String setting : List.of("false", "true")) {
            execGit(root, "config", "core.autocrlf", setting);
            assertEquals(List.of("Raw.txt"), analyzer.compareToWorktree(root, "main")
                    .activeNetChanges().stream().map(DiffFacts.ChangeFact::path).toList());
        }
    }

    @Test
    void stagingAnUnchangedFileChangesTheRequestKeyButRetriesAreStable() throws Exception {
        Path root = initSmallRepo(false);
        Files.writeString(root.resolve("Fee.java"), "class Fee {}\n");
        GitAnalyzer analyzer = new GitAnalyzer();
        var untracked = analyzer.compareToWorktree(root, "main").toChangeJob();
        execGit(root, "add", "Fee.java");
        ChangeSet after = analyzer.compareToWorktree(root, "main");
        var staged = after.toChangeJob();
        assertEquals(untracked.workingTreeSnapshotId(), staged.workingTreeSnapshotId());
        assertEquals(List.of(DiffFacts.Layer.UNTRACKED), untracked.changes().getFirst().layers());
        assertEquals(List.of(DiffFacts.Layer.STAGED), staged.changes().getFirst().layers());
        assertNotEquals(untracked.idempotencyKey(), staged.idempotencyKey());
        assertEquals(staged, analyzer.compareToWorktree(root, "main").toChangeJob());
        var a = new DiffFacts.CriterionRef("AC-A", 1);
        var b = new DiffFacts.CriterionRef("AC-B", 1);
        assertEquals(after.toChangeJob(null, List.of(a, b)), after.toChangeJob(null, List.of(b, a)));
        assertNotEquals(staged.idempotencyKey(), after.deterministicIdempotencyKey(List.of(a)));
        assertEquals("explicit", after.toChangeJob("explicit", List.of()).idempotencyKey());
    }

    @Test
    void reconstructsFixturesDeterministicallyMatchesOracleCommittedJsonAndOpenApi03() throws Exception {
        // Guard: repository fixtures/git/ must never contain nested .git directories
        assertTrue(Files.isDirectory(FIXTURES_GIT_DIR), "fixtures/git directory must exist");
        try (Stream<Path> walk = Files.walk(FIXTURES_GIT_DIR)) {
            List<Path> nestedGit = walk
                    .filter(p -> ".git".equals(p.getFileName() == null ? "" : p.getFileName().toString()))
                    .toList();
            assertEquals(List.of(), nestedGit, "fixtures/git must not contain nested .git directories");
        }
        assertThrows(IOException.class, () -> GitFixtureBuilder.buildMultiLayerRepo(FIXTURES_GIT_DIR));
        assertThrows(IOException.class, () -> GitFixtureBuilder.buildCleanBaselineRepo(FIXTURES_GIT_DIR));

        // Two completely independent temporary reconstructions must produce 100% identical outputs
        Path runA = Files.createDirectory(tempDir.resolve("run-a"));
        Path runB = Files.createDirectory(tempDir.resolve("run-b"));

        GitFixtureBuilder.BuiltFixture builtA = GitFixtureBuilder.buildMultiLayerRepo(runA);
        GitFixtureBuilder.BuiltFixture builtB = GitFixtureBuilder.buildMultiLayerRepo(runB);
        GitFixtureBuilder.BuiltFixture cleanBuilt = GitFixtureBuilder.buildCleanBaselineRepo(runA);

        GitAnalyzer analyzer = new GitAnalyzer();
        ChangeSet setA = analyzer.compareToWorktree(builtA.repoRoot(), builtA.baselineCommitSha());
        ChangeSet setB = analyzer.compareToWorktree(builtB.repoRoot(), builtB.baselineCommitSha());
        ChangeSet cleanSet = analyzer.compareToWorktree(cleanBuilt.repoRoot(), "main");

        assertEquals(setA, setB, "Independent reconstructions must yield identical ChangeSet records");
        String jsonA = setA.toChangeJobJsonString(
                GitFixtureBuilder.MULTI_LAYER_IDEMPOTENCY_KEY, GitFixtureBuilder.DEFAULT_CRITERIA);
        String jsonB = setB.toChangeJobJsonString(
                GitFixtureBuilder.MULTI_LAYER_IDEMPOTENCY_KEY, GitFixtureBuilder.DEFAULT_CRITERIA);
        assertEquals(jsonA, jsonB, "Independent reconstructions must yield byte-identical ChangeJob JSON");

        String emptyJson = cleanSet.toChangeJobJsonString(
                GitFixtureBuilder.EMPTY_DIFF_IDEMPOTENCY_KEY, List.of());

        // Match committed fixtures/git/*.json
        JsonNode committedMulti = JSON.readTree(Files.readString(FIXTURES_GIT_DIR.resolve("change-job-request.json")));
        JsonNode committedEmpty = JSON.readTree(Files.readString(FIXTURES_GIT_DIR.resolve("empty-change-job-request.json")));
        assertEquals(committedMulti, JSON.readTree(jsonA));
        assertEquals(committedEmpty, JSON.readTree(emptyJson));

        // Strict OpenAPI 0.3 schema validation against devcheck-contracts /openapi.json
        JsonNode openApi = readResourceJson("/openapi.json");
        assertEquals("0.3.0", openApi.path("info").path("version").asText());
        JsonNode schemas = openApi.path("components").path("schemas");
        validateAgainstOpenApiSchema(committedMulti, schemas.get("ChangeJob"), schemas, "$");
        validateAgainstOpenApiSchema(committedEmpty, schemas.get("ChangeJob"), schemas, "$");
        DiffFacts.validatePayloadIntegrity(committedMulti, false);
        DiffFacts.validatePayloadIntegrity(committedEmpty, false);

        // Verify every assertion in independent expected-oracle.json
        JsonNode oracle = JSON.readTree(Files.readString(FIXTURES_GIT_DIR.resolve("expected-oracle.json")));
        assertEquals(oracle.path("baselineCommitSha").asText(), setA.baselineCommitSha());
        assertEquals(oracle.path("postBaselineHeadCommitSha").asText(), setA.headCommitSha());
        assertNotEquals(setA.baselineCommitSha(), setA.headCommitSha(), "HEAD advanced after baseline was pinned");
        assertEquals(oracle.path("multiLayerWorkingTreeSnapshotId").asText(), setA.workingTreeSnapshotId());
        assertEquals(oracle.path("cleanBaselineWorkingTreeSnapshotId").asText(), cleanSet.workingTreeSnapshotId());

        // Verify 4-layer path breakdown separately from net result
        for (DiffFacts.Layer layer : DiffFacts.Layer.values()) {
            List<String> expectedLayerPaths = toStringList(oracle.path("expectedLayerPaths").path(layer.name()));
            assertEquals(expectedLayerPaths, setA.layerPaths().get(layer), "Layer mismatch for " + layer);
        }

        // Verify net ChangeFacts and source sides
        Map<String, DiffFacts.SourceChunk> sourceMap = new HashMap<>();
        for (DiffFacts.SourceChunk sc : setA.sources()) {
            sourceMap.put(sc.sourceId(), sc);
        }

        JsonNode expectedChanges = oracle.path("expectedNetChanges");
        assertEquals(expectedChanges.size(), setA.changes().size());
        for (int i = 0; i < expectedChanges.size(); i++) {
            JsonNode exp = expectedChanges.get(i);
            DiffFacts.ChangeFact actual = setA.changes().get(i);
            assertEquals(exp.path("path").asText(), actual.path());
            assertEquals(exp.path("type").asText(), actual.type().name());
            assertEquals(toStringList(exp.path("layers")),
                    actual.layers().stream().map(Enum::name).toList());
            assertEquals(exp.has("oldPath") ? exp.get("oldPath").asText() : null, actual.oldPath());
            assertEquals(exp.has("skipReason") ? exp.get("skipReason").asText() : null,
                    actual.skipReason() == null ? null : actual.skipReason().name());

            List<String> actualSides = actual.sourceRefs().stream()
                    .map(ref -> Objects.requireNonNull(sourceMap.get(ref), "Missing sourceRef " + ref).side().name())
                    .toList();
            assertEquals(toStringList(exp.path("expectedSourceSides")), actualSides);

            if (exp.has("expectedBaselineSnippetContains")) {
                String baseText = actual.sourceRefs().stream()
                        .map(sourceMap::get)
                        .filter(s -> s.side() == DiffFacts.SourceSide.BASELINE)
                        .findFirst().orElseThrow().text();
                assertTrue(baseText.contains(exp.get("expectedBaselineSnippetContains").asText()));
            }
            if (exp.has("expectedWorktreeSnippetContains")) {
                String workText = actual.sourceRefs().stream()
                        .map(sourceMap::get)
                        .filter(s -> s.side() == DiffFacts.SourceSide.WORKTREE)
                        .findFirst().orElseThrow().text();
                assertTrue(workText.contains(exp.get("expectedWorktreeSnippetContains").asText()));
            }
        }

        // Verify 1-hop Java Impact edges
        Map<String, DiffFacts.ChangeFact> changeById = new HashMap<>();
        for (DiffFacts.ChangeFact cf : setA.changes()) {
            changeById.put(cf.changeId(), cf);
        }
        JsonNode expectedImpacts = oracle.path("expectedImpacts");
        assertEquals(expectedImpacts.size(), setA.impacts().size());
        for (int i = 0; i < expectedImpacts.size(); i++) {
            JsonNode expImp = expectedImpacts.get(i);
            DiffFacts.Impact actualImp = setA.impacts().get(i);
            assertEquals(expImp.path("path").asText(), actualImp.path());
            assertTrue(actualImp.reason().contains(expImp.path("mechanism").asText()));
            assertTrue(actualImp.reason().contains(expImp.path("referencedType").asText()));

            List<String> triggerPaths = actualImp.changeIds().stream()
                    .map(cid -> Objects.requireNonNull(changeById.get(cid)).path())
                    .toList();
            assertEquals(toStringList(expImp.path("triggeringChangePaths")), triggerPaths);

            DiffFacts.SourceChunk cited = Objects.requireNonNull(sourceMap.get(actualImp.sourceRefs().getFirst()));
            assertEquals(actualImp.path(), cited.path());
            assertEquals(DiffFacts.SourceSide.WORKTREE, cited.side());
            assertEquals(expImp.path("expectedStartLine").asInt(), cited.startLine());
        }

        // Verify local-only sensitive exclusion counts & zero wire leakage
        Map<String, Integer> expectedSens = new HashMap<>();
        oracle.path("expectedLocalSensitiveExcludedCounts").properties()
                .forEach(e -> expectedSens.put(e.getKey(), e.getValue().asInt()));
        assertEquals(expectedSens, setA.localSensitiveExcludedCounts());

        for (String forbidden : toStringList(oracle.path("negativeAssertions").path("forbiddenWireSubstrings"))) {
            assertFalse(jsonA.contains(forbidden), "Wire JSON must never contain sensitive/excluded token: " + forbidden);
        }
        Set<String> impactedPaths = new HashSet<>(setA.impacts().stream().map(DiffFacts.Impact::path).toList());
        for (String nonImpacted : toStringList(oracle.path("negativeAssertions").path("nonImpactedJavaFiles"))) {
            assertFalse(impactedPaths.contains(nonImpacted), "Must not report false impact on " + nonImpacted);
        }

        // Clean baseline assertions
        assertFalse(cleanSet.hasAnalyzableNetChanges());
        assertEquals(0, cleanSet.changes().size());
        assertEquals(0, cleanSet.impacts().size());
        assertEquals(0, cleanSet.sources().size());
        assertEquals(0, cleanSet.totalLocalSensitiveExcluded());
    }

    @Test
    void ac14BranchResolutionPinnedShaAfterBranchAdvancesAndBoundaryRejections() throws Exception {
        GitAnalyzer analyzer = new GitAnalyzer();

        // 1. Null / missing / non-Maven / multi-module / non-Git / Git-subdirectory rejections
        assertEquals("INVALID_INPUT",
                assertThrows(GitAnalyzer.GitAnalysisException.class,
                        () -> analyzer.compareToWorktree((Path) null, "main")).code());
        assertEquals("INVALID_INPUT",
                assertThrows(GitAnalyzer.GitAnalysisException.class,
                        () -> analyzer.compareToWorktree(tempDir.resolve("does-not-exist"), "main")).code());

        Path emptyDir = Files.createDirectory(tempDir.resolve("empty-dir"));
        assertEquals("INVALID_INPUT",
                assertThrows(GitAnalyzer.GitAnalysisException.class,
                        () -> analyzer.compareToWorktree(emptyDir, "main")).code());

        Path nonGitMaven = Files.createDirectory(tempDir.resolve("non-git-maven"));
        Files.writeString(nonGitMaven.resolve("pom.xml"),
                "<project xmlns='http://maven.apache.org/POM/4.0.0'><modelVersion>4.0.0</modelVersion>"
                        + "<groupId>g</groupId><artifactId>a</artifactId><version>1</version></project>");
        assertEquals("INVALID_INPUT",
                assertThrows(GitAnalyzer.GitAnalysisException.class,
                        () -> analyzer.compareToWorktree(nonGitMaven, "main")).code());

        // 2. Build a real Git repo, test symlinked root & subdirectory rejection
        Path buildRoot = Files.createDirectory(tempDir.resolve("ac14-root"));
        GitFixtureBuilder.BuiltFixture built = GitFixtureBuilder.buildCleanBaselineRepo(buildRoot);
        Path repo = built.repoRoot();

        Path subModuleLike = Files.createDirectories(repo.resolve("nested-sub"));
        Files.copy(repo.resolve("pom.xml"), subModuleLike.resolve("pom.xml"));
        assertEquals("INVALID_INPUT",
                assertThrows(GitAnalyzer.GitAnalysisException.class,
                        () -> analyzer.compareToWorktree(subModuleLike, "main")).code());
        GitFixtureBuilder.deleteTreeQuietly(subModuleLike);

        Path symlinkRoot = tempDir.resolve("symlink-to-repo");
        GitFixtureBuilder.createDirectoryLinkCrossPlatform(symlinkRoot, repo, repo);
        assertEquals("PATH_OUTSIDE_PROJECT",
                assertThrows(GitAnalyzer.GitAnalysisException.class,
                        () -> analyzer.compareToWorktree(symlinkRoot, "main")).code());

        // 3. Out-of-root and sensitive path checks via requireInsideRepository
        for (String badPath : List.of("../outside.java", "C:/outside.java", ".git/config", ".env", "target/X.java")) {
            assertEquals("PATH_OUTSIDE_PROJECT",
                    assertThrows(GitAnalyzer.GitAnalysisException.class,
                            () -> analyzer.requireInsideRepository(repo, badPath)).code());
        }

        // 4. Illegal branch names, revision expressions, and unknown 40-hex commit SHAs
        for (String badRef : List.of("", "   ", "-main", "--upload-pack=evil", "no-such-branch",
                "main~1", "HEAD^", "HEAD", "0123456789abcdef0123456789abcdef01234567", "ABCDEF0123456789ABCDEF0123456789ABCDEF01")) {
            assertEquals("INVALID_INPUT",
                    assertThrows(GitAnalyzer.GitAnalysisException.class,
                            () -> analyzer.compareToWorktree(repo, badRef)).code(),
                    "Expected INVALID_INPUT for ref: " + badRef);
        }

        // 5. Pin baselineCommitSha on main, then advance main with a new commit; comparison against pinned SHA stays anchored!
        String pinnedBaseline = analyzer.resolveBaseline(repo, "main");
        assertEquals(40, pinnedBaseline.length());

        Files.writeString(repo.resolve("src/main/java/demo/pricing/PriceService.java"), """
                package demo.pricing;
                public class PriceService {
                    public int finalPriceCents(int listCents, int discountCents) {
                        return listCents - discountCents - 10;
                    }
                }
                """);
        execGit(repo, "add", "src/main/java/demo/pricing/PriceService.java");
        execGit(repo, "commit", "-m", "Advance main after baseline pinned");

        String movedMainSha = analyzer.resolveBaseline(repo, "main");
        assertNotEquals(pinnedBaseline, movedMainSha);

        // Comparing against moved "main" has 0 changes, while comparing against pinnedBaseline still sees the committed diff!
        ChangeSet vsMovedMain = analyzer.compareToWorktree(repo, "main");
        assertEquals(0, vsMovedMain.changes().size());

        ChangeSet vsPinnedBaseline = analyzer.compareToWorktree(repo, pinnedBaseline);
        assertEquals(pinnedBaseline, vsPinnedBaseline.baselineCommitSha());
        assertEquals(movedMainSha, vsPinnedBaseline.headCommitSha());
        assertEquals(1, vsPinnedBaseline.changes().size());
        assertEquals("src/main/java/demo/pricing/PriceService.java", vsPinnedBaseline.changes().getFirst().path());
        assertEquals(DiffFacts.ChangeType.MODIFIED, vsPinnedBaseline.changes().getFirst().type());
        assertEquals(List.of(DiffFacts.Layer.COMMITTED), vsPinnedBaseline.changes().getFirst().layers());
    }

    @Test
    void ac15StagedThenDeletedCancellationCommittedRevertedInIndexDiskRenameAndDeleteAddFallback() throws Exception {
        Path parent = Files.createDirectory(tempDir.resolve("ac15-cases"));
        GitFixtureBuilder.BuiltFixture built = GitFixtureBuilder.buildCleanBaselineRepo(parent);
        Path repo = built.repoRoot();
        String baseline = built.baselineCommitSha();

        // Case 1: Committed edit after baseline, then reverted in staging + worktree back to baseline bytes
        Path taxFile = repo.resolve("src/main/java/demo/pricing/TaxRounding.java");
        String originalTax = Files.readString(taxFile);
        Files.writeString(taxFile, originalTax.replace("(milliCents + 5) / 10", "0"));
        execGit(repo, "add", "src/main/java/demo/pricing/TaxRounding.java");
        execGit(repo, "commit", "-m", "Modify TaxRounding");
        // Revert in index + worktree
        Files.writeString(taxFile, originalTax);
        execGit(repo, "add", "src/main/java/demo/pricing/TaxRounding.java");

        // Case 2: Brand-new file staged in index, then deleted from worktree -> absent in baseline & worktree -> NO_NET_CHANGE [STAGED, UNSTAGED]
        Path ephemeral = repo.resolve("src/main/java/demo/pricing/EphemeralDraft.java");
        Files.writeString(ephemeral, "package demo.pricing;\npublic class EphemeralDraft {}\n");
        execGit(repo, "add", "src/main/java/demo/pricing/EphemeralDraft.java");
        Files.delete(ephemeral);

        // Case 3: Unstaged disk rename (without git mv) with high content similarity -> paired as RENAMED [UNSTAGED, UNTRACKED]
        Path oldCoupon = repo.resolve("src/main/java/demo/legacy/LegacyCoupon.java");
        String oldCouponText = Files.readString(oldCoupon);
        Files.delete(oldCoupon);
        Path movedCoupon = repo.resolve("src/main/java/demo/legacy/RenamedCoupon.java");
        Files.writeString(movedCoupon, oldCouponText.replace("LegacyCoupon", "RenamedCoupon"));

        // Case 4: Unpairable deletion + unrelated addition -> degrades safely to DELETED + ADDED (never losing either file!)
        Files.delete(repo.resolve("src/main/java/demo/legacy/ObsoleteAudit.java"));
        Files.writeString(repo.resolve("src/main/java/demo/order/CompletelyUnrelatedLedger.java"), """
                package demo.order;
                import java.util.Map;
                import java.util.TreeMap;
                public final class CompletelyUnrelatedLedger {
                    private final Map<String, Long> balances = new TreeMap<>();
                    public void recordEntry(String account, long delta) {
                        balances.merge(account, delta, Long::sum);
                    }
                    public long balanceOf(String account) {
                        return balances.getOrDefault(account, 0L);
                    }
                }
                """);

        ChangeSet cs = new GitAnalyzer().compareToWorktree(repo, baseline);
        Map<String, DiffFacts.ChangeFact> byPath = new HashMap<>();
        cs.changes().forEach(c -> byPath.put(c.path(), c));

        DiffFacts.ChangeFact taxFact = byPath.get("src/main/java/demo/pricing/TaxRounding.java");
        assertNotNull(taxFact);
        assertEquals(DiffFacts.ChangeType.NO_NET_CHANGE, taxFact.type());
        assertEquals(List.of(DiffFacts.Layer.COMMITTED, DiffFacts.Layer.STAGED), taxFact.layers());

        DiffFacts.ChangeFact ephFact = byPath.get("src/main/java/demo/pricing/EphemeralDraft.java");
        assertNotNull(ephFact);
        assertEquals(DiffFacts.ChangeType.NO_NET_CHANGE, ephFact.type());
        assertEquals(List.of(DiffFacts.Layer.STAGED, DiffFacts.Layer.UNSTAGED), ephFact.layers());

        DiffFacts.ChangeFact renamedFact = byPath.get("src/main/java/demo/legacy/RenamedCoupon.java");
        assertNotNull(renamedFact);
        assertEquals(DiffFacts.ChangeType.RENAMED, renamedFact.type());
        assertEquals("src/main/java/demo/legacy/LegacyCoupon.java", renamedFact.oldPath());
        assertEquals(List.of(DiffFacts.Layer.UNSTAGED, DiffFacts.Layer.UNTRACKED), renamedFact.layers());

        DiffFacts.ChangeFact degradedDeleted = byPath.get("src/main/java/demo/legacy/ObsoleteAudit.java");
        assertNotNull(degradedDeleted, "Unpaired deletion must be preserved as DELETED");
        assertEquals(DiffFacts.ChangeType.DELETED, degradedDeleted.type());

        DiffFacts.ChangeFact degradedAdded = byPath.get("src/main/java/demo/order/CompletelyUnrelatedLedger.java");
        assertNotNull(degradedAdded, "Unpaired addition must be preserved as ADDED");
        assertEquals(DiffFacts.ChangeType.ADDED, degradedAdded.type());
    }

    @Test
    void ac02UnreadableNeverDisguisedAsDeletedCredentialExclusionsAndLargeSnippetTruncation() throws Exception {
        Path parent = Files.createDirectory(tempDir.resolve("ac02-cases"));
        GitFixtureBuilder.BuiltFixture built = GitFixtureBuilder.buildCleanBaselineRepo(parent);
        Path repo = built.repoRoot();
        String baseline = built.baselineCommitSha();

        // 1. Credential filenames (.pem, .jks, settings.xml) counted locally ONLY and never emitted on wire
        Files.createDirectories(repo.resolve("certs"));
        Files.writeString(repo.resolve("certs/client.pem"), "dummy-cert-placeholder\n");
        Files.writeString(repo.resolve("certs/signing.jks"), "dummy-jks-placeholder\n");
        Files.writeString(repo.resolve("settings.xml"), "<settings/>\n");

        // 2. Non-allowlisted small text extension (.sh) -> SKIPPED (EXCLUDED)
        Files.writeString(repo.resolve("scripts-helper.sh"), "#!/bin/sh\necho ok\n");

        // 3. Large valid Java file (> 32 KiB OpenAPI chunk cap, <= 256 KiB FILE_LIMIT) -> ADDED with explicit [TRUNCATED: ...] note
        StringBuilder bigJava = new StringBuilder("package demo.pricing;\npublic class GeneratedTable {\n");
        for (int i = 0; i < 900; i++) {
            bigJava.append("    public static final int ENTRY_").append(i)
                    .append(" = ").append(i * 17).append("; // padding comment for snippet bound check\n");
        }
        bigJava.append("}\n");
        assertTrue(bigJava.length() > DiffFacts.MAX_WIRE_CHUNK_CHARS && bigJava.length() < Workspace.FILE_LIMIT);
        Files.writeString(repo.resolve("src/main/java/demo/pricing/GeneratedTable.java"), bigJava.toString());

        // 4. Make a tracked baseline file unreadable on POSIX -> must emit SKIPPED (UNREADABLE), NEVER DELETED!
        Path lockedFile = repo.resolve("src/main/java/demo/legacy/ObsoleteAudit.java");
        boolean supportsPosix = Files.getFileStore(lockedFile).supportsFileAttributeView(PosixFileAttributeView.class);
        Set<PosixFilePermission> originalPerms = supportsPosix ? Files.getPosixFilePermissions(lockedFile) : null;
        try {
            if (supportsPosix) {
                Files.setPosixFilePermissions(lockedFile, EnumSet.noneOf(PosixFilePermission.class));
            }
            ChangeSet cs = new GitAnalyzer().compareToWorktree(repo, baseline);
            String wireJson = cs.toChangeJobJsonString();

            // Sensitive credential filenames must be counted locally and absent from wire
            assertEquals(3, cs.localSensitiveExcludedCounts().get("CREDENTIAL_FILE"));
            for (String secretPath : List.of("client.pem", "signing.jks", "settings.xml")) {
                assertFalse(wireJson.contains(secretPath), "Sensitive path leaked to wire: " + secretPath);
            }

            Map<String, DiffFacts.ChangeFact> byPath = new HashMap<>();
            cs.changes().forEach(c -> byPath.put(c.path(), c));

            // Non-allowlisted .sh file -> SKIPPED (EXCLUDED)
            DiffFacts.ChangeFact shFact = byPath.get("scripts-helper.sh");
            assertNotNull(shFact);
            assertEquals(DiffFacts.ChangeType.SKIPPED, shFact.type());
            assertEquals(DiffFacts.SkipReason.EXCLUDED, shFact.skipReason());

            // Unreadable file check (when POSIX permissions supported)
            if (supportsPosix) {
                DiffFacts.ChangeFact lockedFact = byPath.get("src/main/java/demo/legacy/ObsoleteAudit.java");
                assertNotNull(lockedFact);
                assertNotEquals(DiffFacts.ChangeType.DELETED, lockedFact.type(),
                        "Unreadable file must NEVER masquerade as DELETED");
                assertEquals(DiffFacts.ChangeType.SKIPPED, lockedFact.type());
                assertEquals(DiffFacts.SkipReason.UNREADABLE, lockedFact.skipReason());
            }

            // Truncated snippet check + OpenAPI 0.3 schema conformance
            DiffFacts.ChangeFact bigFact = byPath.get("src/main/java/demo/pricing/GeneratedTable.java");
            assertNotNull(bigFact);
            assertEquals(DiffFacts.ChangeType.ADDED, bigFact.type());
            String chunkId = bigFact.sourceRefs().getFirst();
            DiffFacts.SourceChunk bigChunk = cs.sources().stream()
                    .filter(s -> s.sourceId().equals(chunkId))
                    .findFirst().orElseThrow();
            assertTrue(bigChunk.text().codePointCount(0, bigChunk.text().length()) <= DiffFacts.MAX_WIRE_CHUNK_CHARS);
            assertTrue(bigChunk.text().contains("[TRUNCATED:"), "Truncated snippet must state truncation reason");

            JsonNode schemas = readResourceJson("/openapi.json").path("components").path("schemas");
            validateAgainstOpenApiSchema(JSON.readTree(wireJson), schemas.get("ChangeJob"), schemas, "$");
        } finally {
            if (supportsPosix && originalPerms != null) {
                Files.setPosixFilePermissions(lockedFile, originalPerms);
            }
        }
    }

    @Test
    void ac16IgnoresCommentsStringsTextBlocksSupportsStaticAndWildcardImportsAndConfigStaysFactOnly() throws Exception {
        Path parent = Files.createDirectory(tempDir.resolve("ac16-cases"));
        GitFixtureBuilder.BuiltFixture built = GitFixtureBuilder.buildCleanBaselineRepo(parent);
        Path repo = built.repoRoot();

        // Add decoy class mentioning PriceService ONLY in comments, strings, and text blocks + real static/wildcard/FQN consumers
        Files.writeString(repo.resolve("src/main/java/demo/order/CommentAndStringDecoy.java"), """
                package demo.order;
                // import demo.pricing.PriceService;
                /*
                 * import demo.pricing.PriceService;
                 * PriceService fakeRef = null;
                 */
                public class CommentAndStringDecoy {
                    private static final String LITERAL = "import demo.pricing.PriceService; PriceService";
                    private static final String BLOCK = \"\"\"
                            import demo.pricing.PriceService;
                            new PriceService()
                            \"\"\";
                }
                """);
        Files.writeString(repo.resolve("src/main/java/demo/order/WildcardConsumer.java"), """
                package demo.order;
                import demo.pricing.*;
                public class WildcardConsumer {
                    public PriceService create() { return new PriceService(); }
                }
                """);
        Files.writeString(repo.resolve("src/main/java/demo/order/StaticImportConsumer.java"), """
                package demo.order;
                import static demo.pricing.DiscountRule.MAX_PERCENT;
                public class StaticImportConsumer {
                    public int max() { return MAX_PERCENT; }
                }
                """);
        Files.writeString(repo.resolve("src/main/resources/limits.yml"), "discount:\n  max: 20\n");
        execGit(repo, "add", ".");
        execGit(repo, "commit", "-m", "Setup AC-16 consumers");

        GitAnalyzer analyzer = new GitAnalyzer();
        String baseline = analyzer.resolveBaseline(repo, "main");

        // Now modify PriceService, DiscountRule, and limits.yml in worktree
        Files.writeString(repo.resolve("src/main/java/demo/pricing/PriceService.java"), """
                package demo.pricing;
                public class PriceService {
                    public int finalPriceCents(int listCents, int discountCents) { return listCents; }
                }
                """);
        Files.writeString(repo.resolve("src/main/java/demo/pricing/DiscountRule.java"), """
                package demo.pricing;
                public class DiscountRule {
                    public static final int MAX_PERCENT = 10;
                }
                """);
        Files.writeString(repo.resolve("src/main/resources/limits.yml"), "discount:\n  max: 10\n");

        ChangeSet cs = analyzer.compareToWorktree(repo, baseline);
        Map<String, DiffFacts.Impact> impactByPath = new HashMap<>();
        cs.impacts().forEach(i -> impactByPath.put(i.path(), i));

        assertFalse(impactByPath.containsKey("src/main/java/demo/order/CommentAndStringDecoy.java"),
                "Comments, string literals, and text blocks must never create false impact edges");
        assertTrue(impactByPath.containsKey("src/main/java/demo/order/WildcardConsumer.java"));
        assertTrue(impactByPath.containsKey("src/main/java/demo/order/StaticImportConsumer.java"));

        // limits.yml is recorded as a direct MODIFIED ChangeFact + config clue, with zero fake impact edges pointing to limits.yml
        DiffFacts.ChangeFact ymlChange = cs.changes().stream()
                .filter(c -> "src/main/resources/limits.yml".equals(c.path()))
                .findFirst().orElseThrow();
        assertEquals(DiffFacts.ChangeType.MODIFIED, ymlChange.type());
        assertTrue(cs.impacts().stream().noneMatch(imp -> imp.changeIds().contains(ymlChange.changeId())),
                "Config edits must never fabricate Java import/call impact edges");
        assertTrue(cs.configChangeClues().stream().anyMatch(clue -> clue.contains("src/main/resources/limits.yml")));
    }

    @Test
    void legacy02PayloadCompatibilityUnlocatableSourcesAndNegativeReferenceRejections() throws Exception {
        // 1. Read real legacy 0.2 scenario from devcheck-contracts /http-fixtures.json
        JsonNode httpFixtures = readResourceJson("/http-fixtures.json");
        JsonNode legacyReport = null;
        for (JsonNode route : httpFixtures) {
            if ("GET".equals(route.path("method").asText())
                    && "/api/projects/{projectId}/change-reports".equals(route.path("path").asText())) {
                legacyReport = route.path("scenarios").path("legacy").path("body").get(0);
                break;
            }
        }
        assertNotNull(legacyReport, "Expected legacy 0.2 scenario in http-fixtures.json");
        final JsonNode legacyReportNode = legacyReport;
        assertDoesNotThrow(() -> DiffFacts.validatePayloadIntegrity(legacyReportNode, true));

        // Legacy 0.2 report lacks archived `sources`: resolving any sourceRef must explicitly return UNLOCATABLE without guessing
        String legacyRef = legacyReportNode.path("changes").get(0).path("sourceRefs").get(0).asText();
        DiffFacts.SourceResolution unlocatable = DiffFacts.resolveSourceLocation(legacyReportNode, legacyRef);
        assertEquals(DiffFacts.LocationStatus.UNLOCATABLE, unlocatable.status());
        assertFalse(unlocatable.isLocated());
        assertNull(unlocatable.path());
        assertNull(unlocatable.side());
        assertNotNull(unlocatable.reason());
        assertTrue(unlocatable.reason().startsWith("UNLOCATABLE"));

        // Legacy 0.2 payload that HAS archived `sources` but omits `side`: must locate chunk while keeping side == null (never guessing)
        ObjectNode legacyWithSideOmitted = JSON.createObjectNode();
        legacyWithSideOmitted.put("reportId", "rep-02");
        legacyWithSideOmitted.put("baselineCommitSha", "aa6401324ab023dd5d74d8faa2da1712fc9806b0");
        legacyWithSideOmitted.put("workingTreeSnapshotId", "snap-02");
        ArrayNode legacySources = legacyWithSideOmitted.putArray("sources");
        legacySources.addObject()
                .put("sourceId", "src-02-noside")
                .put("path", "src/main/java/demo/Price.java")
                .put("startLine", 1)
                .put("text", "package demo;\n");
        legacyWithSideOmitted.putArray("changes").addObject()
                .put("changeId", "chg-02")
                .put("path", "src/main/java/demo/Price.java")
                .put("type", "MODIFIED")
                .set("layers", JSON.createArrayNode().add("UNSTAGED"));
        ((ObjectNode) legacyWithSideOmitted.get("changes").get(0))
                .set("sourceRefs", JSON.createArrayNode().add("src-02-noside"));
        legacyWithSideOmitted.putArray("impacts");
        legacyWithSideOmitted.putArray("suggestedChecks");

        assertDoesNotThrow(() -> DiffFacts.validatePayloadIntegrity(legacyWithSideOmitted, true));
        DiffFacts.SourceResolution locatedLegacy =
                DiffFacts.resolveSourceLocation(legacyWithSideOmitted, "src-02-noside");
        assertEquals(DiffFacts.LocationStatus.LOCATED, locatedLegacy.status());
        assertEquals("src/main/java/demo/Price.java", locatedLegacy.path());
        assertEquals(1, locatedLegacy.startLine());
        assertNull(locatedLegacy.side(), "Must not guess side when omitted on legacy 0.2 chunk");

        // 2. Negative integrity & 0.3 contract rejections
        JsonNode validMulti = JSON.readTree(Files.readString(FIXTURES_GIT_DIR.resolve("change-job-request.json")));

        // 2a. SKIPPED missing skipReason rejected
        ObjectNode skippedMissingReason = validMulti.deepCopy();
        for (JsonNode chg : skippedMissingReason.path("changes")) {
            if ("SKIPPED".equals(chg.path("type").asText())) {
                ((ObjectNode) chg).remove("skipReason");
                break;
            }
        }
        assertThrows(IOException.class, () -> DiffFacts.validatePayloadIntegrity(skippedMissingReason, false));

        // 2b. Non-SKIPPED carrying skipReason rejected
        ObjectNode modifiedWithSkipReason = validMulti.deepCopy();
        for (JsonNode chg : modifiedWithSkipReason.path("changes")) {
            if ("MODIFIED".equals(chg.path("type").asText())) {
                ((ObjectNode) chg).put("skipReason", "BINARY");
                break;
            }
        }
        assertThrows(IOException.class, () -> DiffFacts.validatePayloadIntegrity(modifiedWithSkipReason, false));

        // 2c. Unknown sourceRef rejected
        ObjectNode unknownSourceRef = validMulti.deepCopy();
        ((ArrayNode) unknownSourceRef.path("impacts").get(0).path("sourceRefs")).add("src-nonexistent-999");
        assertThrows(IOException.class, () -> DiffFacts.validatePayloadIntegrity(unknownSourceRef, false));

        // 2d. Unknown changeId on Impact rejected
        ObjectNode unknownChangeId = validMulti.deepCopy();
        ((ArrayNode) unknownChangeId.path("impacts").get(0).path("changeIds")).add("chg-nonexistent-999");
        assertThrows(IOException.class, () -> DiffFacts.validatePayloadIntegrity(unknownChangeId, false));

        // 2e. Unknown possibleImpactId on Suggestion rejected
        ObjectNode reportWithBadSuggestion = JSON.createObjectNode();
        reportWithBadSuggestion.put("reportId", "rep-bad");
        reportWithBadSuggestion.put("baselineCommitSha", validMulti.path("baselineCommitSha").asText());
        reportWithBadSuggestion.put("workingTreeSnapshotId", validMulti.path("workingTreeSnapshotId").asText());
        reportWithBadSuggestion.set("changes", validMulti.path("changes").deepCopy());
        reportWithBadSuggestion.set("impacts", validMulti.path("impacts").deepCopy());
        reportWithBadSuggestion.set("sources", validMulti.path("sources").deepCopy());
        ObjectNode badSug = reportWithBadSuggestion.putArray("suggestedChecks").addObject();
        badSug.put("text", "Run tests");
        badSug.set("sourceRefs", JSON.createArrayNode().add(validMulti.path("sources").get(0).path("sourceId").asText()));
        badSug.set("changeIds", JSON.createArrayNode().add(validMulti.path("changes").get(1).path("changeId").asText()));
        badSug.set("possibleImpactIds", JSON.createArrayNode().add("imp-does-not-exist"));
        assertThrows(IOException.class, () -> DiffFacts.validatePayloadIntegrity(reportWithBadSuggestion, false));
    }

    // ---- OpenAPI 3.0.3 Schema Validator (supports $ref, oneOf, not, additionalProperties: false, enums, bounds) ----

    private static void validateAgainstOpenApiSchema(
            JsonNode node, JsonNode schema, JsonNode allSchemas, String path) {
        assertNotNull(node, "Null node at " + path);
        assertFalse(node.isNull() || node.isMissingNode(), "Missing node at " + path);
        if (schema.has("$ref")) {
            String ref = schema.get("$ref").asText();
            String prefix = "#/components/schemas/";
            assertTrue(ref.startsWith(prefix), "Unsupported $ref: " + ref);
            JsonNode target = allSchemas.get(ref.substring(prefix.length()));
            assertNotNull(target, "Unresolved $ref: " + ref);
            validateAgainstOpenApiSchema(node, target, allSchemas, path);
            return;
        }
        if (schema.has("type")) {
            switch (schema.get("type").asText()) {
                case "object" -> validateObjectSchema(node, schema, allSchemas, path);
                case "array" -> validateArraySchema(node, schema, allSchemas, path);
                case "string" -> validateStringSchema(node, schema, path);
                case "integer" -> validateIntegerSchema(node, schema, path);
                case "boolean" -> assertTrue(node.isBoolean(), "Expected boolean at " + path);
                default -> throw new IllegalStateException("Unsupported type at " + path);
            }
        } else if (node.isObject()) {
            validateObjectConstraintsOnly(node, schema, allSchemas, path);
        }
        if (schema.has("not")) {
            boolean matchedForbidden = matchesSubSchema(node, schema.get("not"), allSchemas);
            assertFalse(matchedForbidden, "Node matched forbidden 'not' schema at " + path);
        }
        if (schema.has("oneOf")) {
            int matches = 0;
            for (JsonNode branch : schema.get("oneOf")) {
                if (matchesSubSchema(node, branch, allSchemas)) {
                    matches++;
                }
            }
            assertEquals(1, matches, "Expected exactly 1 'oneOf' branch match at " + path + ", got " + matches);
        }
    }

    private static boolean matchesSubSchema(JsonNode node, JsonNode subSchema, JsonNode allSchemas) {
        try {
            validateAgainstOpenApiSchema(node, subSchema, allSchemas, "$sub");
            return true;
        } catch (AssertionError e) {
            return false;
        }
    }

    private static void validateObjectSchema(
            JsonNode node, JsonNode schema, JsonNode allSchemas, String path) {
        assertTrue(node.isObject(), "Expected object at " + path);
        validateObjectConstraintsOnly(node, schema, allSchemas, path);
    }

    private static void validateObjectConstraintsOnly(
            JsonNode node, JsonNode schema, JsonNode allSchemas, String path) {
        if (schema.has("required")) {
            for (JsonNode req : schema.get("required")) {
                String field = req.asText();
                assertTrue(node.has(field) && !node.get(field).isNull(),
                        "Missing required field '" + field + "' at " + path);
            }
        }
        JsonNode props = schema.path("properties");
        boolean noExtra = schema.has("additionalProperties")
                && schema.get("additionalProperties").isBoolean()
                && !schema.get("additionalProperties").booleanValue();
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            if (props.has(entry.getKey())) {
                validateAgainstOpenApiSchema(
                        entry.getValue(), props.get(entry.getKey()), allSchemas, path + "." + entry.getKey());
            } else if (noExtra) {
                throw new AssertionError("Unexpected property '" + entry.getKey() + "' at " + path);
            }
        }
    }

    private static void validateArraySchema(
            JsonNode node, JsonNode schema, JsonNode allSchemas, String path) {
        assertTrue(node.isArray(), "Expected array at " + path);
        if (schema.has("minItems")) {
            assertTrue(node.size() >= schema.get("minItems").asInt(), "minItems violation at " + path);
        }
        if (schema.has("maxItems")) {
            assertTrue(node.size() <= schema.get("maxItems").asInt(), "maxItems violation at " + path);
        }
        if (schema.has("items")) {
            for (int i = 0; i < node.size(); i++) {
                validateAgainstOpenApiSchema(node.get(i), schema.get("items"), allSchemas, path + "[" + i + "]");
            }
        }
    }

    private static void validateStringSchema(JsonNode node, JsonNode schema, String path) {
        assertTrue(node.isTextual(), "Expected string at " + path);
        String val = node.asText();
        if (schema.has("minLength")) {
            int min = schema.get("minLength").asInt();
            assertTrue(val.length() >= min && (min == 0 || !val.isBlank()), "minLength violation at " + path);
        }
        if (schema.has("maxLength")) {
            assertTrue(val.codePointCount(0, val.length()) <= schema.get("maxLength").asInt(),
                    "maxLength violation at " + path);
        }
        if (schema.has("pattern")) {
            assertTrue(Pattern.compile(schema.get("pattern").asText()).matcher(val).matches(),
                    "pattern violation at " + path);
        }
        if (schema.has("enum")) {
            List<String> allowed = toStringList(schema.get("enum"));
            assertTrue(allowed.contains(val), "enum violation '" + val + "' at " + path);
        }
        if ("date-time".equals(schema.path("format").asText())) {
            try {
                OffsetDateTime.parse(val);
            } catch (DateTimeParseException e) {
                throw new AssertionError("Invalid date-time at " + path);
            }
        }
    }

    private static void validateIntegerSchema(JsonNode node, JsonNode schema, String path) {
        assertTrue(node.isIntegralNumber() && node.canConvertToInt(), "Expected integer at " + path);
        int val = node.intValue();
        if (schema.has("minimum")) {
            assertTrue(val >= schema.get("minimum").asInt(), "minimum violation at " + path);
        }
        if (schema.has("maximum")) {
            assertTrue(val <= schema.get("maximum").asInt(), "maximum violation at " + path);
        }
    }

    private static JsonNode readResourceJson(String resourcePath) throws IOException {
        try (InputStream in = GitFactsTest.class.getResourceAsStream(resourcePath)) {
            if (in != null) {
                return JSON.readTree(in);
            }
        }
        // Fallback for test-only resources in sibling devcheck-contracts module (e.g. http-fixtures.json)
        Path siblingTestRes = Path.of("../devcheck-contracts/src/test/resources" + resourcePath).normalize();
        return JSON.readTree(Files.readString(siblingTestRes));
    }

    private static List<String> toStringList(JsonNode arrayNode) {
        List<String> out = new ArrayList<>();
        if (arrayNode != null && arrayNode.isArray()) {
            arrayNode.forEach(n -> out.add(n.asText()));
        }
        return out;
    }

    private static void execGit(Path repo, String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git", "-C", repo.toString()));
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().keySet().removeIf(k -> k.startsWith("GIT_"));
        pb.environment().put("GIT_AUTHOR_NAME", "Test");
        pb.environment().put("GIT_AUTHOR_EMAIL", "test@devcheck.invalid");
        pb.environment().put("GIT_COMMITTER_NAME", "Test");
        pb.environment().put("GIT_COMMITTER_EMAIL", "test@devcheck.invalid");
        Process proc = pb.start();
        String out = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(proc.waitFor(10, TimeUnit.SECONDS) && proc.exitValue() == 0, "git failed: " + out);
    }
}
