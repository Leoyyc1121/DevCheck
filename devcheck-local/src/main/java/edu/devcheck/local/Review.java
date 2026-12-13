package edu.devcheck.local;

import edu.devcheck.contracts.ContentHashes;
import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import static edu.devcheck.local.Workspace.Scope.*;

/** A one-shot decision made over a frozen preview. Recheck both remote identity and disk inputs. */
public final class Review {
    public enum Action { WRITE, RUN }
    public record Ref(String acId, int revision, int mappingVersion) {}
    public record Context(String projectId, String snapshotId, String sourceHash, List<Ref> criteria) {
        public Context { criteria = List.copyOf(criteria); }
    }
    public record Draft(String path, String code, String hash) {}
    public record Approval(Review preview, Instant approvedAt, boolean overwrite) {}

    private final Workspace workspace;
    private final Action action;
    private final Context context;
    private final Draft draft;
    private final Workspace.Snapshot tests;
    private final String suite;
    private final boolean exists;
    private final AtomicBoolean spent = new AtomicBoolean();

    public Review(Workspace ws, Action action, Context context, Draft draft) throws IOException {
        this.workspace = ws;
        this.action = action;
        this.context = context;
        this.draft = draft;
        this.tests = ws.snapshot(TEST);
        this.suite = tests.hash();
        if (context.criteria().isEmpty() || !ws.snapshot(SOURCE).hash().equals(context.sourceHash()))
            throw new IOException("SNAPSHOT_CONFLICT · 请重新上传快照");
        if (action == Action.WRITE && draft == null) throw new IOException("请先选择草稿");
        exists = draft != null && Files.exists(ws.testTarget(draft.path()), LinkOption.NOFOLLOW_LINKS);
        if (draft != null) {
            if (!ContentHashes.utf8(draft.code()).equals(draft.hash()) || draft.code().isBlank()
                    || draft.code().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > Workspace.FILE_LIMIT)
                throw new IOException("INVALID_DRAFT");
            if (action == Action.RUN && (!exists || !draft.hash().equals(ws.snapshot(TEST).files().get(draft.path()))))
                throw new IOException("草稿未写入或已变化，请重新审核");
        }
    }
    public boolean overwriteRequired() { return action == Action.WRITE && exists; }
    public Workspace.Snapshot tests() { return tests; }
    public String suite() { return suite; }
    public Context context() { return context; }
    public Approval approve(boolean overwrite) throws IOException {
        if (overwriteRequired() && !overwrite) throw new IOException("覆盖需要单独确认");
        return new Approval(this, Instant.now(), overwrite);
    }
    Workspace consume(Approval approval, Action expected, Context current) throws IOException {
        if (approval.preview() != this || action != expected || !spent.compareAndSet(false,true)
                || !context.equals(current) || approval.approvedAt().plusSeconds(120).isBefore(Instant.now())
                || !suite.equals(workspace.snapshot(TEST).hash())
                || !context.sourceHash().equals(workspace.snapshot(SOURCE).hash()))
            throw new IOException("SNAPSHOT_CONFLICT · 批准已失效，请重新确认");
        return workspace;
    }
    public void write(Approval approval, Context current) throws IOException {
        consume(approval, Action.WRITE, current);
        Path target = workspace.testTarget(draft.path());
        if (exists && (!approval.overwrite() || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("需要重新确认覆盖");
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(workspace.testTarget(draft.path()).getParent(),".devcheck-", ".tmp");
        try {
            Files.writeString(tmp, draft.code(), LinkOption.NOFOLLOW_LINKS, StandardOpenOption.TRUNCATE_EXISTING);
            if (!suite.equals(workspace.snapshot(TEST).hash())) throw new IOException("SNAPSHOT_CONFLICT");
            target = workspace.testTarget(draft.path());
            if (exists) Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(tmp, target);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
