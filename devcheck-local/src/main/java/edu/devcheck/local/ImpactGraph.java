package edu.devcheck.local;

import edu.devcheck.contracts.ContentHashes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Deterministic 1-hop static Java impact analyzer (AC-16).
 *
 * <p>Analyzes {@code package}, top-level type declarations ({@code class}, {@code interface},
 * {@code enum}, {@code record}, {@code @interface}), explicit {@code import} / {@code import static}
 * statements, wildcard package imports with actual simple-name usage, inline fully-qualified type
 * references, and same-package type references across workspace {@code .java} files.
 *
 * <p>Comments, Javadocs, string literals, text blocks, and character literals are stripped by a
 * dedicated lexical scanner so commented-out imports or string constants never create false edges.
 * Configuration files ({@code pom.xml}, {@code *.properties}, {@code *.yml}, {@code *.yaml},
 * {@code *.xml}, {@code *.json}) never fabricate Java import or call-graph impact edges.
 */
public final class ImpactGraph {
    public static final String LIMITATION_NOTE =
            "1-hop static Java type/import dependency only (does not claim full call-graph, reflection, or dynamic config coverage)";

    private static final Set<String> CONFIG_EXTENSIONS = Set.of(
            "xml", "properties", "yml", "yaml", "json", "toml", "conf", "ini", "gradle");

    private ImpactGraph() {
    }

    public record DeclaredType(String packageName, String simpleName, String fqn, int declarationLine) {
    }

    public record ImportDecl(String target, boolean isStatic, boolean isWildcard, int line) {
    }

    public record JavaFileFacts(
            String path,
            String packageName,
            List<DeclaredType> declaredTypes,
            List<ImportDecl> imports,
            Map<String, Integer> identifierFirstLines,
            Map<String, Integer> qualifiedFirstLines,
            List<String> rawLines) {
    }

    public record AnalysisResult(
            List<DiffFacts.Impact> impacts,
            List<DiffFacts.SourceChunk> impactSources,
            List<String> configClues) {
    }

    /**
     * Computes 1-hop possible Java impacts from active net changes against current worktree Java sources.
     *
     * @param changes          all ChangeFacts in the current batch
     * @param baselineTexts    project-relative path -> baseline UTF-8 text (for DELETED/MODIFIED/RENAMED oldPath)
     * @param worktreeTexts    project-relative path -> worktree UTF-8 text (all in-scope readable worktree text files)
     */
    public static AnalysisResult analyze(
            List<DiffFacts.ChangeFact> changes,
            Map<String, String> baselineTexts,
            Map<String, String> worktreeTexts) {
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(baselineTexts, "baselineTexts");
        Objects.requireNonNull(worktreeTexts, "worktreeTexts");

        List<String> configClues = new ArrayList<>();
        // fqn -> triggering changeIds + origin descriptions
        Map<String, Set<String>> changedTypeToChangeIds = new TreeMap<>();
        Map<String, DeclaredType> changedTypesByFqn = new TreeMap<>();
        Set<String> selfChangedPathsByFqn = new LinkedHashSet<>();
        Map<String, Set<String>> fqnOriginPaths = new TreeMap<>();

        for (DiffFacts.ChangeFact change : changes) {
            if (!change.type().isNetActive()) {
                // NO_NET_CHANGE and SKIPPED never trigger active net impacts!
                continue;
            }
            if (isConfigFile(change.path())) {
                configClues.add("Direct config change at " + change.path() + " (" + change.type()
                        + "); recorded as change fact without fabricating static Java call/import edges");
                continue;
            }
            // Collect declared Java types from both WORKTREE (current path) and BASELINE (current or oldPath)
            if (isJavaSourceInWorkspace(change.path())) {
                String wtText = worktreeTexts.get(change.path());
                if (wtText != null) {
                    registerChangedJavaTypes(change.changeId(), change.path(), wtText,
                            changedTypeToChangeIds, changedTypesByFqn, fqnOriginPaths);
                }
                String basePathForCurrent = change.type() == DiffFacts.ChangeType.RENAMED ? null : change.path();
                if (basePathForCurrent != null) {
                    String baseText = baselineTexts.get(basePathForCurrent);
                    if (baseText != null) {
                        registerChangedJavaTypes(change.changeId(), change.path(), baseText,
                                changedTypeToChangeIds, changedTypesByFqn, fqnOriginPaths);
                    }
                }
            }
            if (change.oldPath() != null && isJavaSourceInWorkspace(change.oldPath())) {
                String oldBaseText = baselineTexts.get(change.oldPath());
                if (oldBaseText != null) {
                    registerChangedJavaTypes(change.changeId(), change.path(), oldBaseText,
                            changedTypeToChangeIds, changedTypesByFqn, fqnOriginPaths);
                }
            }
        }

        if (changedTypesByFqn.isEmpty()) {
            return new AnalysisResult(List.of(), List.of(), List.copyOf(configClues));
        }

        // Parse all current worktree Java files in scope
        Map<String, JavaFileFacts> worktreeJavaFacts = new TreeMap<>();
        for (Map.Entry<String, String> entry : worktreeTexts.entrySet()) {
            String path = entry.getKey();
            if (isJavaSourceInWorkspace(path)) {
                worktreeJavaFacts.put(path, parseJavaFile(path, entry.getValue()));
            }
        }

        Map<String, DiffFacts.SourceChunk> generatedChunks = new LinkedHashMap<>();
        List<DiffFacts.Impact> impacts = new ArrayList<>();

        for (JavaFileFacts candidate : worktreeJavaFacts.values()) {
            Set<String> triggeringChangeIds = new TreeSet<>();
            Set<String> sourceRefs = new TreeSet<>();
            List<String> evidenceDescriptions = new ArrayList<>();

            // Build map of simple names explicitly imported in candidate from other packages (for shadowing check)
            Map<String, String> explicitSimpleToFqn = new LinkedHashMap<>();
            for (ImportDecl imp : candidate.imports()) {
                if (!imp.isStatic() && !imp.isWildcard()) {
                    int dot = imp.target().lastIndexOf('.');
                    String simple = dot >= 0 ? imp.target().substring(dot + 1) : imp.target();
                    explicitSimpleToFqn.putIfAbsent(simple, imp.target());
                }
            }

            for (Map.Entry<String, DeclaredType> changedEntry : changedTypesByFqn.entrySet()) {
                String fqn = changedEntry.getKey();
                DeclaredType changedType = changedEntry.getValue();
                Set<String> origins = fqnOriginPaths.getOrDefault(fqn, Set.of());
                if (origins.size() == 1 && origins.contains(candidate.path())) {
                    // Never emit a self-impact edge from a file's own declaration to itself
                    continue;
                }
                Set<String> cids = changedTypeToChangeIds.getOrDefault(fqn, Set.of());
                // Exclude changeIds whose current path IS candidate.path()
                List<String> externalCids = cids.stream()
                        .filter(cid -> changes.stream()
                                .noneMatch(cf -> cf.changeId().equals(cid) && cf.path().equals(candidate.path())))
                        .toList();
                if (externalCids.isEmpty()) {
                    continue;
                }

                Match match = find1HopMatch(candidate, changedType, explicitSimpleToFqn);
                if (match != null) {
                    triggeringChangeIds.addAll(externalCids);
                    DiffFacts.SourceChunk chunk = buildLineEvidenceChunk(candidate, match.line());
                    generatedChunks.putIfAbsent(chunk.sourceId(), chunk);
                    sourceRefs.add(chunk.sourceId());
                    evidenceDescriptions.add(match.mechanism() + " " + fqn + " (line " + match.line() + ")");
                }
            }

            if (!triggeringChangeIds.isEmpty() && !sourceRefs.isEmpty()) {
                String reason = String.join("; ", evidenceDescriptions) + " · " + LIMITATION_NOTE;
                impacts.add(DiffFacts.Impact.of03(
                        candidate.path(),
                        reason,
                        List.copyOf(triggeringChangeIds),
                        List.copyOf(sourceRefs)));
            }
        }

        impacts.sort(DiffFacts.IMPACT_ORDER);
        List<DiffFacts.SourceChunk> sortedChunks = generatedChunks.values().stream()
                .sorted(DiffFacts.SOURCE_ORDER)
                .toList();
        return new AnalysisResult(List.copyOf(impacts), sortedChunks, List.copyOf(configClues));
    }

    private record Match(String mechanism, int line) {
    }

    private static Match find1HopMatch(
            JavaFileFacts candidate,
            DeclaredType changedType,
            Map<String, String> explicitSimpleToFqn) {
        String fqn = changedType.fqn();
        // 1. Explicit import or static import
        for (ImportDecl imp : candidate.imports()) {
            if (!imp.isWildcard()) {
                if (imp.target().equals(fqn) || imp.target().startsWith(fqn + ".")) {
                    String kind = imp.isStatic() ? "explicit static import of" : "explicit import of";
                    return new Match(kind, imp.line());
                }
            } else if (imp.isStatic() && (imp.target().equals(fqn) || imp.target().startsWith(fqn + "."))) {
                return new Match("explicit static wildcard import of", imp.line());
            }
        }

        // 2. Wildcard package import + actual simple-name usage in body
        if (!changedType.packageName().isEmpty()) {
            for (ImportDecl imp : candidate.imports()) {
                if (!imp.isStatic() && imp.isWildcard() && imp.target().equals(changedType.packageName())) {
                    String shadowed = explicitSimpleToFqn.get(changedType.simpleName());
                    if (shadowed == null || shadowed.equals(fqn)) {
                        Integer usageLine = candidate.identifierFirstLines().get(changedType.simpleName());
                        if (usageLine != null) {
                            return new Match("wildcard package import + reference to", usageLine);
                        }
                    }
                }
            }
        }

        // 3. Inline fully-qualified reference in body (e.g. demo.pricing.PriceService.of(...))
        Integer qualifiedLine = candidate.qualifiedFirstLines().get(fqn);
        if (qualifiedLine != null) {
            return new Match("qualified type reference to", qualifiedLine);
        }

        // 4. Same-package type reference in body (when not shadowed by an explicit import of another type)
        if (candidate.packageName().equals(changedType.packageName())) {
            String shadowed = explicitSimpleToFqn.get(changedType.simpleName());
            if (shadowed == null || shadowed.equals(fqn)) {
                boolean declaresSameSimpleName = candidate.declaredTypes().stream()
                        .anyMatch(d -> d.simpleName().equals(changedType.simpleName()));
                if (!declaresSameSimpleName) {
                    Integer usageLine = candidate.identifierFirstLines().get(changedType.simpleName());
                    if (usageLine != null) {
                        return new Match("same-package reference to", usageLine);
                    }
                }
            }
        }
        return null;
    }

    private static DiffFacts.SourceChunk buildLineEvidenceChunk(JavaFileFacts file, int line1Based) {
        List<String> lines = file.rawLines();
        int safeLine = Math.max(1, Math.min(line1Based, Math.max(1, lines.size())));
        int endIdx = Math.min(lines.size(), safeLine + 1); // 1-2 lines starting at exact referencing line
        StringBuilder snippet = new StringBuilder();
        for (int i = safeLine - 1; i < endIdx; i++) {
            snippet.append(lines.get(i)).append('\n');
        }
        return DiffFacts.SourceChunk.of(DiffFacts.SourceSide.WORKTREE, file.path(), safeLine, snippet.toString());
    }

    private static void registerChangedJavaTypes(
            String changeId,
            String originPath,
            String javaSource,
            Map<String, Set<String>> changedTypeToChangeIds,
            Map<String, DeclaredType> changedTypesByFqn,
            Map<String, Set<String>> fqnOriginPaths) {
        JavaFileFacts facts = parseJavaFile(originPath, javaSource);
        for (DeclaredType declared : facts.declaredTypes()) {
            changedTypesByFqn.putIfAbsent(declared.fqn(), declared);
            changedTypeToChangeIds.computeIfAbsent(declared.fqn(), k -> new TreeSet<>()).add(changeId);
            fqnOriginPaths.computeIfAbsent(declared.fqn(), k -> new TreeSet<>()).add(originPath);
        }
    }

    public static boolean isJavaSourceInWorkspace(String relativePath) {
        return relativePath != null && relativePath.endsWith(".java");
    }

    public static boolean isConfigFile(String relativePath) {
        if (relativePath == null || relativePath.endsWith(".java")) {
            return false;
        }
        String fileName = relativePath.substring(relativePath.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (fileName.equals("pom.xml")) {
            return true;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        return CONFIG_EXTENSIONS.contains(fileName.substring(dot + 1));
    }

    // ---- Comment / String / Text-Block Safe Java Lexical Scanner & Top-Level Fact Parser ----

    private enum TokenType {
        IDENT,
        SYMBOL
    }

    private record Token(TokenType type, String text, int line) {
    }

    public static JavaFileFacts parseJavaFile(String rawPath, String source) {
        String path = ContentHashes.relativePath(rawPath);
        List<String> rawLines = DiffFacts.splitLinesPreservingOrder(source);
        List<Token> tokens = tokenizeJava(source);

        String packageName = "";
        List<ImportDecl> imports = new ArrayList<>();
        List<DeclaredType> declaredTypes = new ArrayList<>();
        Map<String, Integer> identifierFirstLines = new LinkedHashMap<>();
        Map<String, Integer> qualifiedFirstLines = new LinkedHashMap<>();

        int n = tokens.size();
        int i = 0;

        // Optional leading annotations before `package` (e.g. package-info.java)
        int scan = skipLeadingPackageAnnotations(tokens, 0);
        if (scan < n && isIdent(tokens.get(scan), "package")) {
            int start = scan + 1;
            StringBuilder pkg = new StringBuilder();
            int cursor = start;
            while (cursor < n && !isSymbol(tokens.get(cursor), ";")) {
                Token t = tokens.get(cursor);
                if (t.type() == TokenType.IDENT || isSymbol(t, ".")) {
                    pkg.append(t.text());
                }
                cursor++;
            }
            packageName = pkg.toString();
            i = Math.min(n, cursor + 1);
        }

        // Parse top-level import declarations
        while (i < n) {
            if (isSymbol(tokens.get(i), ";")) {
                i++;
                continue;
            }
            if (!isIdent(tokens.get(i), "import")) {
                break;
            }
            int importLine = tokens.get(i).line();
            i++;
            boolean isStatic = false;
            if (i < n && isIdent(tokens.get(i), "static")) {
                isStatic = true;
                i++;
            }
            List<String> parts = new ArrayList<>();
            boolean wildcard = false;
            while (i < n && !isSymbol(tokens.get(i), ";")) {
                Token t = tokens.get(i);
                if (isSymbol(t, "*")) {
                    wildcard = true;
                } else if (t.type() == TokenType.IDENT) {
                    parts.add(t.text());
                }
                i++;
            }
            if (i < n && isSymbol(tokens.get(i), ";")) {
                i++;
            }
            if (!parts.isEmpty()) {
                String target = String.join(".", parts);
                imports.add(new ImportDecl(target, isStatic, wildcard, importLine));
            }
        }

        int bodyStart = i;
        int braceDepth = 0;
        int parenDepth = 0;
        for (int idx = bodyStart; idx < n; idx++) {
            Token tok = tokens.get(idx);
            if (tok.type() == TokenType.SYMBOL) {
                switch (tok.text()) {
                    case "(" -> parenDepth++;
                    case ")" -> parenDepth = Math.max(0, parenDepth - 1);
                    case "{" -> braceDepth++;
                    case "}" -> braceDepth = Math.max(0, braceDepth - 1);
                    default -> {
                    }
                }
                if (braceDepth == 0 && parenDepth == 0 && "@".equals(tok.text())
                        && idx + 2 < n && isIdent(tokens.get(idx + 1), "interface")
                        && tokens.get(idx + 2).type() == TokenType.IDENT) {
                    Token nameTok = tokens.get(idx + 2);
                    String fqn = packageName.isEmpty() ? nameTok.text() : packageName + "." + nameTok.text();
                    declaredTypes.add(new DeclaredType(packageName, nameTok.text(), fqn, nameTok.line()));
                }
                continue;
            }

            // tok is IDENT
            if (braceDepth == 0 && parenDepth == 0) {
                String kw = tok.text();
                boolean isTypeKeyword = "class".equals(kw) || "interface".equals(kw)
                        || "enum".equals(kw) || "record".equals(kw);
                if (isTypeKeyword && !(idx > 0 && isSymbol(tokens.get(idx - 1), "@"))
                        && !(idx > 0 && isSymbol(tokens.get(idx - 1), "."))) {
                    if (idx + 1 < n && tokens.get(idx + 1).type() == TokenType.IDENT) {
                        Token nameTok = tokens.get(idx + 1);
                        String fqn = packageName.isEmpty() ? nameTok.text() : packageName + "." + nameTok.text();
                        declaredTypes.add(new DeclaredType(packageName, nameTok.text(), fqn, nameTok.line()));
                    }
                }
            }

            // Record unqualified identifier usages (ignoring member field/method accesses `obj.Name`)
            boolean precededByDot = idx > bodyStart && isSymbol(tokens.get(idx - 1), ".");
            if (!precededByDot && !JAVA_KEYWORDS.contains(tok.text())) {
                identifierFirstLines.putIfAbsent(tok.text(), tok.line());
            }

            // Record dotted qualified names starting at this identifier (e.g. demo.pricing.PriceService)
            if (!precededByDot && idx + 2 < n && isSymbol(tokens.get(idx + 1), ".")) {
                StringBuilder qn = new StringBuilder(tok.text());
                int cur = idx + 1;
                while (cur + 1 < n && isSymbol(tokens.get(cur), ".")
                        && tokens.get(cur + 1).type() == TokenType.IDENT) {
                    qn.append('.').append(tokens.get(cur + 1).text());
                    qualifiedFirstLines.putIfAbsent(qn.toString(), tok.line());
                    cur += 2;
                }
            }
        }

        return new JavaFileFacts(
                path,
                packageName,
                List.copyOf(declaredTypes),
                List.copyOf(imports),
                Collections.unmodifiableMap(identifierFirstLines),
                Collections.unmodifiableMap(qualifiedFirstLines),
                rawLines);
    }

    private static int skipLeadingPackageAnnotations(List<Token> tokens, int start) {
        int i = start;
        int n = tokens.size();
        while (i < n && isSymbol(tokens.get(i), "@")) {
            if (i + 1 < n && isIdent(tokens.get(i + 1), "interface")) {
                return i; // `@interface` type declaration, not a package annotation
            }
            i++; // consume '@'
            while (i < n && (tokens.get(i).type() == TokenType.IDENT || isSymbol(tokens.get(i), "."))) {
                i++;
            }
            if (i < n && isSymbol(tokens.get(i), "(")) {
                int depth = 1;
                i++;
                while (i < n && depth > 0) {
                    if (isSymbol(tokens.get(i), "(")) {
                        depth++;
                    } else if (isSymbol(tokens.get(i), ")")) {
                        depth--;
                    }
                    i++;
                }
            }
        }
        return i;
    }

    private static boolean isIdent(Token t, String expected) {
        return t.type() == TokenType.IDENT && expected.equals(t.text());
    }

    private static boolean isSymbol(Token t, String expected) {
        return t.type() == TokenType.SYMBOL && expected.equals(t.text());
    }

    private static List<Token> tokenizeJava(String src) {
        List<Token> out = new ArrayList<>();
        int len = src.length();
        int i = 0;
        int line = 1;

        while (i < len) {
            char c = src.charAt(i);
            if (c == '\n') {
                line++;
                i++;
                continue;
            }
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            // Line comment //
            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '/') {
                i += 2;
                while (i < len && src.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            // Block comment /* ... */
            if (c == '/' && i + 1 < len && src.charAt(i + 1) == '*') {
                i += 2;
                while (i < len) {
                    char bc = src.charAt(i);
                    if (bc == '\n') {
                        line++;
                        i++;
                    } else if (bc == '*' && i + 1 < len && src.charAt(i + 1) == '/') {
                        i += 2;
                        break;
                    } else {
                        i++;
                    }
                }
                continue;
            }
            // Text block """ ... """
            if (c == '"' && i + 2 < len && src.charAt(i + 1) == '"' && src.charAt(i + 2) == '"') {
                i += 3;
                while (i < len) {
                    char tc = src.charAt(i);
                    if (tc == '\n') {
                        line++;
                        i++;
                    } else if (tc == '\\' && i + 1 < len) {
                        if (src.charAt(i + 1) == '\n') {
                            line++;
                        }
                        i += 2;
                    } else if (tc == '"' && i + 2 < len && src.charAt(i + 1) == '"' && src.charAt(i + 2) == '"') {
                        i += 3;
                        break;
                    } else {
                        i++;
                    }
                }
                continue;
            }
            // Normal string literal "..."
            if (c == '"') {
                i++;
                while (i < len) {
                    char sc = src.charAt(i);
                    if (sc == '\n') {
                        line++;
                        i++;
                        break;
                    } else if (sc == '\\' && i + 1 < len) {
                        i += 2;
                    } else if (sc == '"') {
                        i++;
                        break;
                    } else {
                        i++;
                    }
                }
                continue;
            }
            // Character literal '...'
            if (c == '\'') {
                i++;
                while (i < len) {
                    char cc = src.charAt(i);
                    if (cc == '\n') {
                        line++;
                        i++;
                        break;
                    } else if (cc == '\\' && i + 1 < len) {
                        i += 2;
                    } else if (cc == '\'') {
                        i++;
                        break;
                    } else {
                        i++;
                    }
                }
                continue;
            }
            // Java identifier
            if (Character.isJavaIdentifierStart(c)) {
                int start = i;
                i++;
                while (i < len && Character.isJavaIdentifierPart(src.charAt(i))) {
                    i++;
                }
                out.add(new Token(TokenType.IDENT, src.substring(start, i), line));
                continue;
            }
            // Single-character punctuation / operator symbols relevant to syntax
            if (c == '{' || c == '}' || c == '(' || c == ')' || c == '[' || c == ']'
                    || c == ';' || c == '.' || c == ',' || c == '*' || c == '@' || c == '<' || c == '>') {
                out.add(new Token(TokenType.SYMBOL, String.valueOf(c), line));
            }
            i++;
        }
        return out;
    }

    private static final Set<String> JAVA_KEYWORDS = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
            "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "true", "false", "null", "var", "record", "sealed", "non", "permits", "yield");
}
