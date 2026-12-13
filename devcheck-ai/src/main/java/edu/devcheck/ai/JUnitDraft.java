package edu.devcheck.ai;

import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import javax.lang.model.element.Modifier;
import javax.lang.model.type.TypeKind;
import javax.tools.*;
import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.util.List;

/** Parse one in-memory source unit. Never run processors, resolve project code or emit class files. */
final class JUnitDraft {
    private static final String ROOT = "src/test/java/";
    private static final String TEST = "org.junit.jupiter.api.Test";

    private JUnitDraft() {}

    static boolean valid(String path, String code) {
        if (path.length() > 400 || !path.matches("src/test/java/(?:[a-zA-Z_$][a-zA-Z0-9_$]*/)*[a-zA-Z_$][a-zA-Z0-9_$]*\\.java"))
            return false;
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - ".java".length());
        if (!(name.startsWith("Test") || name.endsWith("Test") || name.endsWith("Tests") || name.endsWith("TestCase")))
            return false;
        var source = new SimpleJavaFileObject(URI.create("mem:///" + path), JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return code; }
        };
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) return false;
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var files = compiler.getStandardFileManager(diagnostics, null, null)) {
            var task = (JavacTask) compiler.getTask(new StringWriter(), files, diagnostics,
                    List.of("-proc:none", "--source", "21"), null, List.of(source));
            var unit = task.parse().iterator().next();
            if (diagnostics.getDiagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR)) return false;
            String pkg = unit.getPackageName() == null ? "" : unit.getPackageName().toString().replace('.', '/') + "/";
            if (!path.equals(ROOT + pkg + name + ".java")) return false;
            boolean imported = unit.getImports().stream().filter(i -> !i.isStatic())
                    .map(i -> i.getQualifiedIdentifier().toString())
                    .anyMatch(i -> TEST.equals(i) || "org.junit.jupiter.api.*".equals(i));
            boolean found = false;
            for (var type : unit.getTypeDecls()) {
                if (!(type instanceof ClassTree c)) continue;
                if (!c.getSimpleName().contentEquals(name)) {
                    if (c.getModifiers().getFlags().contains(Modifier.PUBLIC)) return false;
                    continue;
                }
                if (found || c.getKind()!=Tree.Kind.CLASS || c.getModifiers().getFlags().contains(Modifier.ABSTRACT))
                    return false;
                found = c.getMembers().stream().anyMatch(m -> m instanceof MethodTree method && testMethod(method, imported));
                if (!found) return false;
            }
            return found;
        } catch (IOException | RuntimeException | StackOverflowError malformed) {
            // Never return compiler diagnostics containing user code.
            return false;
        }
    }

    private static boolean testMethod(MethodTree method, boolean imported) {
        var flags = method.getModifiers().getFlags();
        if (method.getBody()==null || flags.contains(Modifier.PRIVATE) || flags.contains(Modifier.STATIC)
                || !(method.getReturnType() instanceof PrimitiveTypeTree result) || result.getPrimitiveTypeKind()!=TypeKind.VOID)
            return false;
        return method.getModifiers().getAnnotations().stream().map(a -> a.getAnnotationType().toString())
                .anyMatch(a -> TEST.equals(a) || imported && "Test".equals(a));
    }
}
