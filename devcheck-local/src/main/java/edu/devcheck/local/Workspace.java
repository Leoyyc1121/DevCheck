package edu.devcheck.local;

import edu.devcheck.contracts.ContentHashes;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Single-module workspace. All wire paths are project-relative and use '/'. */
public final class Workspace {
    public enum Scope { SOURCE, TEST, WORKTREE }
    public record Snapshot(Map<String,String> files) {
        public Snapshot { files = Collections.unmodifiableMap(new TreeMap<>(files)); }
        public String hash() { return ContentHashes.manifest(files); }
    }
    public record Chunk(String sourceId, String path, int startLine, String text) {}
    public record Selection(Snapshot manifest, List<Chunk> chunks) {}
    public static final int FILE_LIMIT = 256 * 1024;
    private static final Set<String> IGNORED = Set.of("target","build","out","node_modules","dist","vendor");
    private static final Pattern TEXT = Pattern.compile(".*\\.(java|kt|xml|properties|yml|yaml|json|toml|gradle|sql|txt|md|css|html|js|ts|conf|ini)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SECRETS = Pattern.compile("(?i)-----BEGIN [^\\n]*PRIVATE KEY|(?:password|passwd|api[_-]?key|secret|authorization|access[_-]?token)[\"']?\\s*[:=]\\s*[\"']?[^\\s\"'$<>]+|\\b(?:gh[pousr]_|sk-)[A-Za-z0-9_-]{16,}");
    private final Path root;

    public Workspace(Path directory) throws IOException {
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS) || link(directory))
            throw new IOException("请选择真实的项目目录");
        root = directory.toRealPath();
        if (!Files.isRegularFile(inside("pom.xml"), NOFOLLOW_LINKS))
            throw new IOException("INVALID_INPUT · 目录缺少 pom.xml");
        try {
            var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setNamespaceAware(true);
            var doc = factory.newDocumentBuilder().parse(inside("pom.xml").toFile());
            if (!"project".equals(doc.getDocumentElement().getLocalName())
                    || doc.getElementsByTagNameNS("*","artifactId").getLength() == 0)
                throw new IOException("无效的 Maven 项目");
            if (doc.getElementsByTagNameNS("*","modules").getLength() > 0)
                throw new IOException("请选择单个 Maven 模块");
        } catch (javax.xml.parsers.ParserConfigurationException | org.xml.sax.SAXException e) {
            throw new IOException("无法解析 pom.xml");
        }
    }

    public Path root() { return root; }

    private static boolean link(Path p) throws IOException {
        return Files.isSymbolicLink(p) || (Files.exists(p, NOFOLLOW_LINKS)
                && Files.readAttributes(p, BasicFileAttributes.class, NOFOLLOW_LINKS).isOther());
    }

    static boolean excluded(String segment) {
        String lower = segment.toLowerCase(Locale.ROOT);
        return lower.startsWith(".") || IGNORED.contains(lower) || lower.contains("credential")
                || lower.contains("secret") || lower.contains("keystore") || lower.contains("private_key")
                || lower.endsWith(".pem") || lower.endsWith(".key") || lower.endsWith(".p12")
                || lower.endsWith(".jks") || lower.equals("settings.xml");
    }

    Path inside(String relative) throws IOException {
        String clean;
        try { clean = ContentHashes.relativePath(relative); }
        catch (IllegalArgumentException e) { throw new IOException("PATH_OUTSIDE_PROJECT"); }
        Path path = root;
        for (String name : clean.split("/")) {
            if (name.contains(":") || name.endsWith(".") || name.endsWith(" ") || name.indexOf('\n') >= 0)
                throw new IOException("PATH_OUTSIDE_PROJECT");
            path = path.resolve(name);
            if (link(path) || !path.startsWith(root)) throw new IOException("PATH_OUTSIDE_PROJECT · 拒绝链接");
        }
        return path;
    }

    public Path requireInsideRoot(String relative) throws IOException {
        for (String name : relative.replace('\\','/').split("/"))
            if (excluded(name)) throw new IOException("PATH_OUTSIDE_PROJECT · 已排除");
        return inside(relative);
    }

    public static void checkPublicText(String text) throws IOException {
        if (SECRETS.matcher(text).find() || text.indexOf('\0') >= 0)
            throw new IOException("检测到敏感内容或二进制数据，禁止上传");
    }

    public String readText(String relative) throws IOException {
        Path file = requireInsideRoot(relative);
        if (!TEXT.matcher(relative).matches() || !Files.isRegularFile(file, NOFOLLOW_LINKS)
                || Files.size(file) > FILE_LIMIT) throw new IOException("仅支持 256 KiB 以内的文本文件");
        String text = Files.readString(file);
        checkPublicText(text);
        return text;
    }

    public Snapshot snapshot(Scope scope) throws IOException {
        Map<String,String> files = new TreeMap<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.equals(root) && (excluded(dir.getFileName().toString()) || link(dir)))
                    return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String path = root.relativize(file).toString().replace('\\','/');
                if (attrs.isRegularFile() && !excluded(file.getFileName().toString())
                        && TEXT.matcher(path).matches() && !link(file)) {
                    boolean test = path.startsWith("src/test/");
                    if (scope == Scope.WORKTREE || (scope == Scope.TEST && test)
                            || (scope == Scope.SOURCE && !test && (path.startsWith("src/main/")
                                || path.matches("(?i).*[.](xml|properties|yml|yaml|json|toml|conf|ini|gradle)")))) {
                        if (attrs.size() > FILE_LIMIT) throw new IOException("文件超过 256 KiB · " + path);
                        files.put(path, ContentHashes.sha256(Files.readAllBytes(requireInsideRoot(path))));
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        if (scope == Scope.SOURCE && !files.containsKey("pom.xml")) throw new IOException("缺少 pom.xml");
        return new Snapshot(files);
    }

    public Selection select(List<String> paths) throws IOException {
        if (paths.isEmpty() || paths.size() > 8 || paths.stream().distinct().count() != paths.size())
            throw new IOException("请选择 1–8 个不同的源码或配置文件");
        var manifest = snapshot(Scope.SOURCE);
        List<Chunk> chunks = new ArrayList<>();
        int size = 0;
        for (String path : paths) {
            if (!manifest.files.containsKey(path)) throw new IOException("PATH_OUTSIDE_PROJECT");
            String text = readText(path);
            if (!ContentHashes.utf8(text).equals(manifest.files.get(path))) throw new IOException("SNAPSHOT_CONFLICT");
            size += text.getBytes(StandardCharsets.UTF_8).length;
            if (size > 32768 || text.isBlank()) throw new IOException("选中文件不能为空且总量不得超过 32 KiB");
            chunks.add(new Chunk("src-" + ContentHashes.utf8(path).substring(0,16), path, 1, text));
        }
        return new Selection(manifest, List.copyOf(chunks));
    }

    public Path testTarget(String name) throws IOException {
        if (!name.matches("src/test/java/(?:[\\p{L}_$][\\p{L}\\p{N}_$]*/)*[\\p{L}_$][\\p{L}\\p{N}_$]*\\.java"))
            throw new IOException("PATH_OUTSIDE_PROJECT · 仅可写入 src/test/java");
        return requireInsideRoot(name);
    }
}
