package edu.devcheck.server.spi;

import edu.devcheck.ai.*;
import edu.devcheck.contracts.ModelSession;
import edu.devcheck.server.support.*;
import jakarta.ws.rs.core.HttpHeaders;
import java.util.Map;
import java.util.Set;

/** Bound to the current POST. Captured by its job only, never stored in the global registry. */
public final class ModelAccess {
    private ModelAccess() {}

    public static ModelTasks resolve(HttpHeaders headers,String binding) {
        if (Boolean.getBoolean("devcheck.draft.disabled")) return null;
        return resolveRequest(headers, binding);
    }

    static ModelTasks resolveRequest(HttpHeaders headers, String binding) {
        if (headers==null || ServerConfig.testHandlersEnabled()) return null;
        String mode = headers.getHeaderString("X-DevCheck-Model-Mode");
        String profile = headers.getHeaderString("X-DevCheck-Model-Profile");
        String sealed = headers.getHeaderString("X-DevCheck-Model-Key");
        if (mode==null && profile==null && sealed==null) return null;
        try {
            if (!ChatClient.PROFILE.equals(profile) || !"REAL".equals(ServerConfig.serverMode()))
                throw new IllegalArgumentException();
            if ("backend".equals(mode) && sealed==null) {
                // Integration-only loopback double with its own synthetic key.
                int port = Integer.getInteger("devcheck.test.modelPort",0);
                if (port!=0) return new ModelTasks(ChatClient.localTest(port));
                if (profile.equals(System.getenv("DEV_CHECK_MODEL_PROFILE")))
                    return new ModelTasks(new ChatClient(System.getenv("DEV_CHECK_MODEL_KEY")));
            }
            if ("session".equals(mode) && sealed!=null) {
                var session = new ModelSession(System.getenv(ModelSession.ENV));
                String key = session.open(binding,sealed);
                int port = Integer.getInteger("devcheck.test.modelPort",0);
                if (port!=0) return new ModelTasks(ChatClient.localTest(port));
                return new ModelTasks(new ChatClient(key));
            }
        } catch (Exception invalid) {
            // Never include headers or the underlying exception in the response.
        }
        throw DevCheckApiException.invalidInput("Model authorization unavailable");
    }

    public static DraftJobHandler handler(ModelTasks tasks) {
        return request -> {
            try {
                return generate(tasks,request);
            } catch (ChatClient.Rejected rejected) {
                throw new DevCheckApiException(502,"MODEL_HTTP_" + rejected.status(), rejected.getMessage());
            } catch (IllegalArgumentException invalid) {
                throw new DevCheckApiException(400,"INVALID_DRAFT","Draft or source validation failed");
            }
        };
    }

    private static DraftJobHandler.Candidate generate(ModelTasks tasks,
            edu.devcheck.contracts.AnalysisHandler.Request<DraftJobHandler.Input> request) throws Exception {
        var input = request.input();
        var ac = input.criterion();
        var snapshot = input.snapshot();
        var selected = Set.copyOf(ac.selectedPaths());
        var sources = snapshot.chunks().stream().filter(s->selected.contains(s.path()))
                .map(s->new ModelTasks.Source(s.sourceId(),s.path(),s.startLine(),s.text())).toList();
        if (!sources.stream().map(ModelTasks.Source::path).toList().containsAll(selected))
            throw new IllegalArgumentException("Missing selected source");
        var draft = tasks.draft(new ModelTasks.Input(ac.acId(),ac.revision(),ac.text(),
                snapshot.snapshotId(),sources),request.deadline());
        var provenance = DevCheckJson.toJson(Map.of("requestHash",draft.requestHash(),
                "responseHash",draft.responseHash(),"revision",ac.revision(),
                "sourceIds",sources.stream().map(ModelTasks.Source::sourceId).toList()));
        return new DraftJobHandler.Candidate(null,draft.path(),draft.code(),null,
                draft.refs(),ChatClient.PROFILE,provenance);
    }
}
