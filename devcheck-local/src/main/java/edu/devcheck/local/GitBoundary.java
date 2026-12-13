package edu.devcheck.local;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

public record GitBoundary(Workspace workspace) {
    private String git(String... args) throws IOException, InterruptedException {
        var command = new java.util.ArrayList<>(java.util.List.of("git","-C",workspace.root().toString()));
        command.addAll(java.util.List.of(args));
        var pb = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.environment().keySet().removeIf(k -> k.startsWith("GIT_"));
        Process proc = pb.start();
        try {
            if (!proc.waitFor(5, TimeUnit.SECONDS) || proc.exitValue() != 0)
                throw new IOException("无法识别 Git 仓库或分支");
            return new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        } finally { proc.destroyForcibly(); }
    }
    public boolean isRepository() throws InterruptedException {
        try { return Path.of(git("rev-parse","--show-toplevel")).toRealPath().equals(workspace.root()); }
        catch (IOException e) { return false; }
    }
    public String resolveBaseline(String branch) throws IOException, InterruptedException {
        if (!isRepository() || branch.isBlank() || branch.startsWith("-")) throw new IOException("无效仓库或分支");
        String ref = "refs/heads/" + branch;
        git("check-ref-format", ref);
        String sha = git("rev-parse","--verify","--end-of-options",ref + "^{commit}");
        if (!sha.matches("[0-9a-f]{40}")) throw new IOException("无效 SHA");
        return sha;
    }
}
