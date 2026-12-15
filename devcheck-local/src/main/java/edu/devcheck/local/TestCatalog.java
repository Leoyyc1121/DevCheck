package edu.devcheck.local;

import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import edu.devcheck.contracts.ContentHashes;

import javax.lang.model.element.Modifier;
import javax.tools.*;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

/** Discover selectable JUnit 5 methods by parsing only. No test classes or processors are loaded. */
public final class TestCatalog {
    private TestCatalog() {}
    public record Catalog(List<String> keys, int unavailable) {}

    public static Catalog scan(Workspace ws) throws IOException {
        var keys = new TreeSet<String>();
        int unavailable = 0;
        var sources = new ArrayList<String>();
        for (String path : ws.snapshot(Workspace.Scope.TEST).files().keySet()) {
            if (!path.endsWith(".java")) continue;
            try { sources.add(ws.readText(path)); }
            catch (IOException ignored) { unavailable++; }
            if (sources.size() >= 50) {
                unavailable += parse(sources, keys);
                sources.clear();
            }
        }
        if (!sources.isEmpty()) unavailable += parse(sources, keys);
        return new Catalog(List.copyOf(keys), unavailable);
    }

    public static List<String> methods(String code) {
        var keys = new LinkedHashSet<String>();
        parse(List.of(code), keys);
        return List.copyOf(keys);
    }

    private static int parse(List<String> sources, Set<String> keys) {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) return sources.size();
        var files = new ArrayList<JavaFileObject>();
        for (String source : sources) {
            files.add(new SimpleJavaFileObject(URI.create("mem:///Unit"+files.size()+".java"), JavaFileObject.Kind.SOURCE) {
                @Override public CharSequence getCharContent(boolean ignore) { return source; }
            });
        }
        var errors = new HashSet<JavaFileObject>();
        DiagnosticListener<JavaFileObject> listener = d -> {
            if (d.getKind() == Diagnostic.Kind.ERROR) errors.add(d.getSource());
        };
        try (var manager = compiler.getStandardFileManager(listener, null, null)) {
            var task = (JavacTask) compiler.getTask(new StringWriter(),manager,listener,
                    List.of("-proc:none","--source","21"),null,files);
            for (var unit : task.parse()) {
                if (errors.contains(unit.getSourceFile())) continue;
                String prefix = unit.getPackageName()==null ? "" : unit.getPackageName()+".";
                boolean imported = unit.getImports().stream().map(i->i.getQualifiedIdentifier().toString())
                        .anyMatch(s->s.equals("org.junit.jupiter.api.Test") || s.equals("org.junit.jupiter.api.*"));
                for (var decl : unit.getTypeDecls()) if (decl instanceof ClassTree type)
                    collect(type,prefix,imported,keys);
            }
            return errors.size();
        } catch (IOException | RuntimeException malformed) { return sources.size(); }
    }

    private static void collect(ClassTree type,String prefix,boolean imported,Set<String> keys) {
        String owner = prefix+type.getSimpleName();
        for (var member : type.getMembers()) {
            if (member instanceof ClassTree nested) collect(nested,owner+"$",imported,keys);
            if (!(member instanceof MethodTree method) || method.getBody()==null || !method.getParameters().isEmpty()
                    || !"void".equals(String.valueOf(method.getReturnType()))) continue;
            var mods = method.getModifiers();
            if (mods.getFlags().contains(Modifier.PRIVATE) || mods.getFlags().contains(Modifier.STATIC)) continue;
            if (mods.getAnnotations().stream().map(a->a.getAnnotationType().toString())
                    .anyMatch(a->a.equals("org.junit.jupiter.api.Test") || imported && a.equals("Test")))
                keys.add(owner+"#"+method.getName());
        }
    }

    /** An optional local preview for same-target drafts. Decline if a constructor or self reference needs editing. */
    public static Review.Draft separate(Review.Draft original,String acId) throws IOException {
        if (!ContentHashes.utf8(original.code()).equals(original.hash())) throw new IOException("INVALID_DRAFT");
        String path=original.path();
        if (!path.endsWith(".java")) throw new IOException("测试文件名无效");
        String old=path.substring(path.lastIndexOf('/')+1,path.length()-5);
        String name=old.replaceFirst("Tests?$","")+"_"+ContentHashes.utf8(acId).substring(0,8)+"Test";
        String token="(?<![\\p{javaJavaIdentifierPart}])"+Pattern.quote(old)+"(?![\\p{javaJavaIdentifierPart}])";
        var decl=Pattern.compile("\\bclass\\s+("+token+")").matcher(original.code());
        if (!decl.find() || Pattern.compile(token).matcher(original.code()).results().limit(2).count()!=1)
            throw new IOException("类名存在其他引用，无法安全改名。请先在本地检查冲突。");
        String code=original.code().substring(0,decl.start(1))+name+original.code().substring(decl.end(1));
        if (methods(code).stream().noneMatch(k->k.contains(name+"#"))) throw new IOException("无法识别独立测试类");
        return new Review.Draft(path.substring(0,path.lastIndexOf('/')+1)+name+".java",code,ContentHashes.utf8(code));
    }
}
