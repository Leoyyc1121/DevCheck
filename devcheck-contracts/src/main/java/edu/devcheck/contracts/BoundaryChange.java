package edu.devcheck.contracts;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** A verifiable change in whether equality satisfies one Java comparison, derived from pinned sources. */
public record BoundaryChange(String baselineSourceId, String worktreeSourceId,
                             String left, String baselineOperator, String worktreeOperator, String right) {
    public record Source(String sourceId, String path, int startLine, String text, String side) {}

    private static final String OPERAND = "(?:[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*"
            + "|-?(?:0|[1-9][0-9]{0,11}))";
    private static final Pattern COMPARISON = Pattern.compile(
            "(if\\s*\\(|return\\s+)\\s*(" + OPERAND + ")\\s*(>=|<=|>|<)\\s*(" + OPERAND + ")\\s*(.*)");

    /** Require one complete, unambiguous pair; source order and the current checkout are irrelevant. */
    public static Optional<BoundaryChange> detect(String type, String path, String oldPath, List<Source> sources) {
        boolean rename = "RENAMED".equals(type);
        if ((!rename && !"MODIFIED".equals(type)) || !path.endsWith(".java") || sources.size() != 2)
            return Optional.empty();
        Source before = sources.getFirst();
        Source after = sources.getLast();
        if ("BASELINE".equals(after.side())) {
            before = sources.getLast();
            after = sources.getFirst();
        }
        if (!"BASELINE".equals(before.side()) || !"WORKTREE".equals(after.side())
                || before.sourceId().equals(after.sourceId()) || !path.equals(after.path())
                || !before.path().equals(rename ? oldPath : path)
                || !complete(before) || !complete(after)) return Optional.empty();

        var a = before.text().lines().map(String::strip).toList();
        var b = after.text().lines().map(String::strip).toList();
        if (a.size() != b.size()) return Optional.empty();
        int line = -1;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals(b.get(i))) continue;
            if (line >= 0) return Optional.empty();
            line = i;
        }
        if (line < 0) return Optional.empty();
        var old = COMPARISON.matcher(a.get(line));
        var current = COMPARISON.matcher(b.get(line));
        if (!old.matches() || !current.matches()
                || !old.group(1).strip().equals(current.group(1).strip())
                || !old.group(2).equals(current.group(2)) || !old.group(4).equals(current.group(4))
                || !old.group(5).equals(current.group(5))
                || !old.group(5).startsWith(old.group(1).startsWith("if") ? ")" : ";")
                || old.group(3).charAt(0) != current.group(3).charAt(0)
                || old.group(3).equals(current.group(3))) return Optional.empty();
        return Optional.of(new BoundaryChange(before.sourceId(), after.sourceId(), old.group(2),
                old.group(3), current.group(3), old.group(4)));
    }

    private static boolean complete(Source source) {
        // Skip partial snippets and ambiguous lexical contexts instead of interpreting commented-out code.
        String text = source.text();
        return source.startLine() == 1 && !text.contains("... [TRUNCATED:")
                && !text.contains("/*") && !text.contains("\"\"\"") && !text.contains("\\u");
    }

    public String baseline() { return left + " " + baselineOperator + " " + right; }
    public String worktree() { return left + " " + worktreeOperator + " " + right; }
    public boolean includesEquality() { return worktreeOperator.endsWith("="); }

    // Direction is rendered by the application. Keep free-form suggestions about effects and tests.
    private static final Pattern RESTATES_DIRECTION = Pattern.compile(
            "(?iu)[<>≥≤]|\\b(?:inclusive|exclusive|inclusively|exclusively|previously|formerly|"
            + "tighten(?:s|ed|ing)?|loosen(?:s|ed|ing)?|now|no longer|used to|instead of)\\b"
            + "|\\bfrom\\b.*\\bto\\b|\\b(?:changed|switched|went|moved)\\s+(?:to|from)\\b"
            + "|包含等|含等|不含|包括等|排除等|等号|收紧|放宽|改为|改成|变为|变成|现在|不再|原本|之前|从.+到");

    // A full report also discusses other modules. Version words in those sections (e.g. 从总价改为明细)
    // alone are not assertions about whether a comparison includes the exact boundary.
    private static final Pattern COMPARISON_CLAIM = Pattern.compile(
            "(?iu)[<>≥≤]|\\b(?:inclusive|exclusive|inclusively|exclusively)\\b"
            + "|等号|大于等于|小于等于|(?:包?含|包括|排除)(?:了)?(?:相等|等于|边界|临界值|门槛值)"
            + "|(?:相等|等于|边界|临界值|门槛值).{0,8}(?:被包含|被排除|不再包含|变为成立|变为不成立)");

    public boolean permitsOverview(Collection<String> refs, String... sections) {
        if (!refs.contains(baselineSourceId) || !refs.contains(worktreeSourceId)) return false;
        for (String line : sections) if (COMPARISON_CLAIM.matcher(line).find()) return false;
        return true;
    }

    public boolean permits(Collection<String> refs, String text, String reason) {
        return refs.contains(baselineSourceId) && refs.contains(worktreeSourceId)
                && !RESTATES_DIRECTION.matcher(text).find() && !RESTATES_DIRECTION.matcher(reason).find();
    }
}
