package edu.devcheck.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Reproducible temporary Git repository builder for DEV-006 (M2) and M3 (DEV-007, DEV-008).
 *
 * <p>Constructs real multi-layer and clean-baseline Git repositories inside temporary directories
 * (e.g. JUnit {@code @TempDir} or {@code target/git-fixture-work}), with pinned author/committer
 * identities, UTC timestamps, and UTF-8 LF file contents so every rebuild yields identical
 * 40-hex {@code baselineCommitSha}, {@code workingTreeSnapshotId}, deterministic IDs, and JSON requests.
 *
 * <p>Strictly forbids creating nested {@code .git} directories inside {@code fixtures/git/}.
 */
public final class GitFixtureBuilder {
    public static final String BASELINE_TIMESTAMP = "2026-12-11T08:00:00Z";
    public static final String POST_BASELINE_TIMESTAMP = "2026-12-11T08:05:00Z";
    public static final String FIXTURE_AUTHOR_NAME = "DevCheck Fixture";
    public static final String FIXTURE_AUTHOR_EMAIL = "fixture@devcheck.invalid";
    public static final List<DiffFacts.CriterionRef> DEFAULT_CRITERIA = List.of(
            new DiffFacts.CriterionRef("AC-PRICE-01", 1));
    public static final String MULTI_LAYER_IDEMPOTENCY_KEY = "fixture-dev006-multilayer-03";
    public static final String EMPTY_DIFF_IDEMPOTENCY_KEY = "fixture-dev006-empty-03";

    private static final String POM_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0"
                     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                     xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                <modelVersion>4.0.0</modelVersion>
                <groupId>edu.devcheck.fixture</groupId>
                <artifactId>pricing-fixture</artifactId>
                <version>0.1.0-SNAPSHOT</version>
            </project>
            """;

    private static final String GITIGNORE = "target/\n";

    private static final String PRICE_SERVICE_BASELINE = """
            package demo.pricing;

            public class PriceService {
                public int finalPriceCents(int listCents, int discountCents) {
                    if (listCents < 0 || discountCents < 0) {
                        throw new IllegalArgumentException("Negative amount");
                    }
                    return Math.max(0, listCents - discountCents);
                }
            }
            """;

    private static final String PRICE_SERVICE_COMMITTED = """
            package demo.pricing;

            public class PriceService {
                private static final int MAX_DISCOUNT_CENTS = 5000;

                public int finalPriceCents(int listCents, int discountCents) {
                    if (listCents < 0 || discountCents < 0 || discountCents > MAX_DISCOUNT_CENTS) {
                        throw new IllegalArgumentException("Invalid price or discount cap exceeded");
                    }
                    return Math.max(0, listCents - discountCents);
                }
            }
            """;

    private static final String INVOICE_CALCULATOR = """
            package demo.pricing;

            public class InvoiceCalculator {
                private final PriceService priceService = new PriceService();

                public int totalWithTaxCents(int listCents, int discountCents, int taxCents) {
                    return priceService.finalPriceCents(listCents, discountCents) + taxCents;
                }
            }
            """;

    private static final String ORDER_SERVICE = """
            package demo.order;

            import demo.pricing.PriceService;

            public class OrderService {
                private final PriceService pricing = new PriceService();

                public int checkoutCents(int subtotalCents, int couponCents) {
                    return pricing.finalPriceCents(subtotalCents, couponCents);
                }
            }
            """;

    private static final String PRICE_SERVICE_TEST = """
            package demo.pricing;

            public class PriceServiceTest {
                public void verifiesDiscountCap() {
                    PriceService service = new PriceService();
                    if (service.finalPriceCents(1000, 200) != 800) {
                        throw new AssertionError("Unexpected price");
                    }
                }
            }
            """;

    private static final String TAX_ROUNDING_BASELINE = """
            package demo.pricing;

            public final class TaxRounding {
                private TaxRounding() {
                }

                public static int roundHalfUpCents(int milliCents) {
                    return (milliCents + 5) / 10;
                }
            }
            """;

    private static final String TAX_ROUNDING_TEMP_COMMIT = """
            package demo.pricing;

            public final class TaxRounding {
                private TaxRounding() {
                }

                public static int roundHalfUpCents(int milliCents) {
                    return milliCents / 10;
                }
            }
            """;

    private static final String TAX_CONSUMER = """
            package demo.order;

            import demo.pricing.TaxRounding;

            public class TaxConsumer {
                public int computeTaxCents(int milliTax) {
                    return TaxRounding.roundHalfUpCents(milliTax);
                }
            }
            """;

    private static final String DISCOUNT_RULE_BASELINE = """
            package demo.pricing;

            public class DiscountRule {
                public static final int MAX_PERCENT = 20;

                public boolean allowsPercent(int percent) {
                    return percent >= 0 && percent <= MAX_PERCENT;
                }
            }
            """;

    private static final String DISCOUNT_RULE_STAGED = """
            package demo.pricing;

            public class DiscountRule {
                public static final int MAX_PERCENT = 25;

                public boolean allowsPercent(int percent) {
                    return percent >= 0 && percent <= MAX_PERCENT;
                }
            }
            """;

    private static final String DISCOUNT_RULE_WORKTREE = """
            package demo.pricing;

            public class DiscountRule {
                public static final int MAX_PERCENT = 15;

                public boolean allowsPercent(int percent) {
                    return percent >= 0 && percent <= MAX_PERCENT;
                }
            }
            """;

    private static final String LEGACY_COUPON_BASELINE = """
            package demo.legacy;

            public class LegacyCoupon {
                private final String code;
                private final int offCents;

                public LegacyCoupon(String code, int offCents) {
                    this.code = code;
                    this.offCents = offCents;
                }

                public String code() {
                    return code;
                }

                public int offCents() {
                    return offCents;
                }
            }
            """;

    private static final String COUPON_POLICY_RENAMED = """
            package demo.pricing;

            public class CouponPolicy {
                private final String code;
                private final int offCents;

                public CouponPolicy(String code, int offCents) {
                    this.code = code;
                    this.offCents = offCents;
                }

                public String code() {
                    return code;
                }

                public int offCents() {
                    return offCents;
                }
            }
            """;

    private static final String COUPON_CHECKOUT = """
            package demo.order;

            import demo.legacy.LegacyCoupon;

            public class CouponCheckout {
                public int extractDiscount(LegacyCoupon coupon) {
                    return coupon.offCents();
                }
            }
            """;

    private static final String OBSOLETE_AUDIT_BASELINE = """
            package demo.legacy;

            public class ObsoleteAudit {
                public String legacyTag() {
                    return "LEGACY_V1";
                }
            }
            """;

    private static final String PROMOTION_BANNER_UNTRACKED = """
            package demo.pricing;

            public record PromotionBanner(String label, int bonusCents) {
            }
            """;

    private static final String APP_PROPERTIES_BASELINE = """
            pricing.currency=CNY
            pricing.maxDiscountPercent=20
            """;

    private static final String APP_PROPERTIES_WORKTREE = """
            pricing.currency=CNY
            pricing.maxDiscountPercent=15
            """;

    private GitFixtureBuilder() {
    }

    public record BuiltFixture(
            Path repoRoot,
            String baselineBranch,
            String baselineCommitSha,
            String headCommitSha) {
    }

    /**
     * Reconstructs the clean baseline Git repository (0 net changes against {@code main}).
     */
    public static BuiltFixture buildCleanBaselineRepo(Path parentTempDir) throws IOException, InterruptedException {
        guardNotInsideFixturesGit(parentTempDir);
        Path repo = Files.createDirectories(parentTempDir.resolve("clean-baseline-repo"));
        initBaselineCommit(repo);
        GitAnalyzer analyzer = new GitAnalyzer();
        String baselineSha = analyzer.resolveBaseline(repo, "main");
        return new BuiltFixture(repo, "main", baselineSha, baselineSha);
    }

    /**
     * Reconstructs the full multi-layer Git repository covering COMMITTED, STAGED, UNSTAGED, UNTRACKED,
     * NO_NET_CHANGE cancellation, staged-then-overwritten edit, RENAMED, DELETED, ADDED, 1-hop Java impacts,
     * config edit without fake Java edges, SKIPPED (BINARY, OVERSIZE, SYMLINK, EXCLUDED), and sensitive
     * local-only exclusions (.env + secret-content file).
     */
    public static BuiltFixture buildMultiLayerRepo(Path parentTempDir) throws IOException, InterruptedException {
        guardNotInsideFixturesGit(parentTempDir);
        Path repo = Files.createDirectories(parentTempDir.resolve("multi-layer-repo"));
        initBaselineCommit(repo);

        GitAnalyzer analyzer = new GitAnalyzer();
        String baselineSha = analyzer.resolveBaseline(repo, "main");

        // Layer 1: COMMITTED (post-baseline commit advancing main/HEAD while baselineSha remains pinned)
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/PriceService.java"), PRICE_SERVICE_COMMITTED);
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/TaxRounding.java"), TAX_ROUNDING_TEMP_COMMIT);
        runGit(repo, POST_BASELINE_TIMESTAMP, "add",
                "src/main/java/demo/pricing/PriceService.java",
                "src/main/java/demo/pricing/TaxRounding.java");
        runGit(repo, POST_BASELINE_TIMESTAMP, "commit", "-m", "Post-baseline pricing commit");
        String headSha = analyzer.resolveBaseline(repo, "main");

        // Layer 2: STAGED (HEAD -> index)
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/DiscountRule.java"), DISCOUNT_RULE_STAGED);
        runGit(repo, POST_BASELINE_TIMESTAMP, "add", "src/main/java/demo/pricing/DiscountRule.java");

        runGit(repo, POST_BASELINE_TIMESTAMP, "mv",
                "src/main/java/demo/legacy/LegacyCoupon.java",
                "src/main/java/demo/pricing/CouponPolicy.java");
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/CouponPolicy.java"), COUPON_POLICY_RENAMED);
        runGit(repo, POST_BASELINE_TIMESTAMP, "add", "src/main/java/demo/pricing/CouponPolicy.java");

        // Layer 3: UNSTAGED (index -> worktree)
        // 3a. Revert TaxRounding.java in worktree back to exact baseline bytes -> NO_NET_CHANGE [COMMITTED, UNSTAGED]
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/TaxRounding.java"), TAX_ROUNDING_BASELINE);
        // 3b. Overwrite staged DiscountRule.java in worktree -> MODIFIED [STAGED, UNSTAGED]
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/DiscountRule.java"), DISCOUNT_RULE_WORKTREE);
        // 3c. Delete ObsoleteAudit.java in worktree without git rm -> DELETED [UNSTAGED]
        Files.delete(repo.resolve("src/main/java/demo/legacy/ObsoleteAudit.java"));
        // 3d. Modify config application.properties in worktree -> MODIFIED [UNSTAGED] (zero fake Java impacts)
        writeUtf8Lf(repo.resolve("src/main/resources/application.properties"), APP_PROPERTIES_WORKTREE);

        // Layer 4: UNTRACKED, SKIPPED, EXCLUDED, and SENSITIVE local-only items
        // 4a. Untracked valid Java text file -> ADDED [UNTRACKED]
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/PromotionBanner.java"), PROMOTION_BANNER_UNTRACKED);

        // 4b. Binary file -> SKIPPED (BINARY) [UNTRACKED]
        Path binaryFile = repo.resolve("src/main/resources/logo.bin");
        Files.createDirectories(binaryFile.getParent());
        Files.write(binaryFile, new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x00, 0x0D, 0x0A, 0x1A, 0x0A});

        // 4c. Oversize text file (> 256 KiB) -> SKIPPED (OVERSIZE) [UNTRACKED]
        Path oversizeFile = repo.resolve("docs/oversize-report.txt");
        Files.createDirectories(oversizeFile.getParent());
        String line64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcde\n";
        writeUtf8Lf(oversizeFile, line64.repeat(4200)); // 268,800 bytes > 262,144 (256 KiB)

        // 4d. Symlink pointing outside project root -> SKIPPED (SYMLINK) [UNTRACKED]
        Path outsideDir = Files.createDirectories(parentTempDir.resolve("external-symlink-target"));
        writeUtf8Lf(outsideDir.resolve("OutsideOnly.java"), "class OutsideOnly {}\n");
        Path linkPath = repo.resolve("src/main/resources/external-link");
        createDirectoryLinkCrossPlatform(linkPath, outsideDir, Path.of("../../../../external-symlink-target"));

        // 4e. Ignored target/ build output -> collapsed to path "target", SKIPPED (EXCLUDED) [UNTRACKED]
        writeUtf8Lf(repo.resolve("target/classes/CompiledMarker.txt"), "generated build output\n");

        // 4f. Sensitive .env file -> counted locally ONLY (ENV_FILE: 1), never emitted on wire
        writeUtf8Lf(repo.resolve(".env"), "DEVCHECK_FIXTURE_ONLY=1\n");

        // 4g. Sensitive secret-content file with normal filename -> counted locally ONLY (SECRET_CONTENT: 1), never emitted on wire
        String syntheticSecretLine = "provider.api_" + "key=" + "sk-" + "f".repeat(24) + "\n";
        writeUtf8Lf(repo.resolve("src/main/resources/local-provider.properties"), syntheticSecretLine);

        return new BuiltFixture(repo, "main", baselineSha, headSha);
    }

    private static void initBaselineCommit(Path repo) throws IOException, InterruptedException {
        runGit(repo, BASELINE_TIMESTAMP, "init", "-b", "main");
        runGit(repo, BASELINE_TIMESTAMP, "config", "core.autocrlf", "false");
        runGit(repo, BASELINE_TIMESTAMP, "config", "commit.gpgsign", "false");
        runGit(repo, BASELINE_TIMESTAMP, "config", "user.name", FIXTURE_AUTHOR_NAME);
        runGit(repo, BASELINE_TIMESTAMP, "config", "user.email", FIXTURE_AUTHOR_EMAIL);

        writeUtf8Lf(repo.resolve("pom.xml"), POM_XML);
        writeUtf8Lf(repo.resolve(".gitignore"), GITIGNORE);
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/PriceService.java"), PRICE_SERVICE_BASELINE);
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/InvoiceCalculator.java"), INVOICE_CALCULATOR);
        writeUtf8Lf(repo.resolve("src/main/java/demo/order/OrderService.java"), ORDER_SERVICE);
        writeUtf8Lf(repo.resolve("src/test/java/demo/pricing/PriceServiceTest.java"), PRICE_SERVICE_TEST);
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/TaxRounding.java"), TAX_ROUNDING_BASELINE);
        writeUtf8Lf(repo.resolve("src/main/java/demo/order/TaxConsumer.java"), TAX_CONSUMER);
        writeUtf8Lf(repo.resolve("src/main/java/demo/pricing/DiscountRule.java"), DISCOUNT_RULE_BASELINE);
        writeUtf8Lf(repo.resolve("src/main/java/demo/legacy/LegacyCoupon.java"), LEGACY_COUPON_BASELINE);
        writeUtf8Lf(repo.resolve("src/main/java/demo/order/CouponCheckout.java"), COUPON_CHECKOUT);
        writeUtf8Lf(repo.resolve("src/main/java/demo/legacy/ObsoleteAudit.java"), OBSOLETE_AUDIT_BASELINE);
        writeUtf8Lf(repo.resolve("src/main/resources/application.properties"), APP_PROPERTIES_BASELINE);

        runGit(repo, BASELINE_TIMESTAMP, "add", ".");
        runGit(repo, BASELINE_TIMESTAMP, "commit", "-m", "Baseline fixture commit");
    }

    static void createDirectoryLinkCrossPlatform(Path linkPath, Path absoluteTarget, Path relativeTarget)
            throws IOException, InterruptedException {
        Files.createDirectories(linkPath.getParent());
        try {
            Files.createSymbolicLink(linkPath, relativeTarget);
        } catch (FileSystemException | UnsupportedOperationException denied) {
            if (!System.getProperty("os.name", "").startsWith("Windows")) {
                throw denied;
            }
            Process proc = new ProcessBuilder(
                    "cmd.exe", "/c", "mklink", "/J", linkPath.toString(), absoluteTarget.toString()).start();
            if (!proc.waitFor(5, TimeUnit.SECONDS) || proc.exitValue() != 0) {
                throw new IOException("Windows mklink /J failed for fixture link");
            }
        }
    }

    private static void guardNotInsideFixturesGit(Path targetDir) throws IOException {
        Objects.requireNonNull(targetDir, "targetDir");
        String normalized = targetDir.toAbsolutePath().normalize().toString().replace('\\', '/');
        if (normalized.endsWith("/fixtures/git") || normalized.contains("/fixtures/git/")) {
            throw new IOException("PATH_OUTSIDE_PROJECT · 禁止在仓库 fixtures/git/ 内创建嵌套 .git 临时仓库");
        }
    }

    private static void writeUtf8Lf(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        String lfText = text.replace("\r\n", "\n");
        Files.write(file, lfText.getBytes(StandardCharsets.UTF_8));
    }

    private static void runGit(Path repo, String timestamp, String... args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.add("-C");
        cmd.add(repo.toString());
        cmd.addAll(List.of(args));

        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.keySet().removeIf(k -> k.startsWith("GIT_"));
        env.put("LC_ALL", "C");
        env.put("GIT_AUTHOR_NAME", FIXTURE_AUTHOR_NAME);
        env.put("GIT_AUTHOR_EMAIL", FIXTURE_AUTHOR_EMAIL);
        env.put("GIT_AUTHOR_DATE", timestamp);
        env.put("GIT_COMMITTER_NAME", FIXTURE_AUTHOR_NAME);
        env.put("GIT_COMMITTER_EMAIL", FIXTURE_AUTHOR_EMAIL);
        env.put("GIT_COMMITTER_DATE", timestamp);

        Process proc = pb.start();
        String output;
        try {
            output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!proc.waitFor(10, TimeUnit.SECONDS) || proc.exitValue() != 0) {
                throw new IOException("Fixture git command failed (" + String.join(" ", args) + "): " + output);
            }
        } finally {
            if (proc.isAlive()) {
                proc.destroyForcibly();
            }
        }
    }

    public static void deleteTreeQuietly(Path dir) {
        if (dir == null || !Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                    Files.deleteIfExists(d);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup of temp fixture directory
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: GitFixtureBuilder <--write-requests|--verify|--build-temp> <path>");
            System.exit(2);
        }
        String mode = args[0];
        Path target = Path.of(args[1]).toAbsolutePath().normalize();
        GitAnalyzer analyzer = new GitAnalyzer();
        ObjectMapper mapper = new ObjectMapper();

        if ("--build-temp".equals(mode)) {
            guardNotInsideFixturesGit(target);
            Files.createDirectories(target);
            BuiltFixture multi = buildMultiLayerRepo(target);
            BuiltFixture clean = buildCleanBaselineRepo(target);
            ChangeSet cs = analyzer.compareToWorktree(multi.repoRoot(), multi.baselineCommitSha());
            System.out.println("multiLayerRepo=" + multi.repoRoot());
            System.out.println("cleanBaselineRepo=" + clean.repoRoot());
            System.out.println("baselineCommitSha=" + cs.baselineCommitSha());
            System.out.println("headCommitSha=" + cs.headCommitSha());
            System.out.println("workingTreeSnapshotId=" + cs.workingTreeSnapshotId());
            System.out.println("changes=" + cs.changes().size() + ", activeNetChanges=" + cs.activeNetChanges().size()
                    + ", impacts=" + cs.impacts().size() + ", sources=" + cs.sources().size()
                    + ", localSensitiveExcluded=" + cs.localSensitiveExcludedCounts());
            return;
        }

        Path tempWork = Files.createTempDirectory("devcheck-git-fixture-");
        try {
            BuiltFixture multi = buildMultiLayerRepo(tempWork);
            BuiltFixture clean = buildCleanBaselineRepo(tempWork);
            ChangeSet multiSet = analyzer.compareToWorktree(multi.repoRoot(), multi.baselineCommitSha());
            ChangeSet cleanSet = analyzer.compareToWorktree(clean.repoRoot(), clean.baselineCommitSha());

            String multiJson = multiSet.toChangeJobJsonString(MULTI_LAYER_IDEMPOTENCY_KEY, DEFAULT_CRITERIA);
            String emptyJson = cleanSet.toChangeJobJsonString(EMPTY_DIFF_IDEMPOTENCY_KEY, List.of());

            if ("--write-requests".equals(mode)) {
                Files.createDirectories(target);
                writeUtf8Lf(target.resolve("change-job-request.json"), multiJson);
                writeUtf8Lf(target.resolve("empty-change-job-request.json"), emptyJson);
                System.out.println("Wrote change-job-request.json and empty-change-job-request.json to " + target);
                System.out.println("baselineCommitSha=" + multiSet.baselineCommitSha());
                System.out.println("headCommitSha=" + multiSet.headCommitSha());
                System.out.println("multiWorkingTreeSnapshotId=" + multiSet.workingTreeSnapshotId());
                System.out.println("cleanWorkingTreeSnapshotId=" + cleanSet.workingTreeSnapshotId());
                System.out.println("localSensitiveExcludedCounts=" + multiSet.localSensitiveExcludedCounts());
            } else if ("--verify".equals(mode)) {
                JsonNode expectedMulti = mapper.readTree(Files.readString(target.resolve("change-job-request.json")));
                JsonNode expectedEmpty = mapper.readTree(Files.readString(target.resolve("empty-change-job-request.json")));
                JsonNode actualMulti = mapper.readTree(multiJson);
                JsonNode actualEmpty = mapper.readTree(emptyJson);
                if (!expectedMulti.equals(actualMulti)) {
                    throw new IllegalStateException("Mismatch against fixtures/git/change-job-request.json");
                }
                if (!expectedEmpty.equals(actualEmpty)) {
                    throw new IllegalStateException("Mismatch against fixtures/git/empty-change-job-request.json");
                }
                System.out.println("VERIFIED: Reconstructed Git fixtures match committed JSON payloads 100%.");
                System.out.println("baselineCommitSha=" + multiSet.baselineCommitSha());
                System.out.println("workingTreeSnapshotId=" + multiSet.workingTreeSnapshotId());
            } else {
                throw new IllegalArgumentException("Unknown mode: " + mode);
            }
        } finally {
            deleteTreeQuietly(tempWork);
        }
    }
}
