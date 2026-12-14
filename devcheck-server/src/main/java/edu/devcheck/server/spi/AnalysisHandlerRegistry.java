package edu.devcheck.server.spi;

import edu.devcheck.contracts.AnalysisHandler;
import edu.devcheck.contracts.EvidenceExplanation;
import edu.devcheck.server.support.ServerConfig;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.util.Optional;

/**
 * Central registry for M2/M3 business processors ({@link DraftJobHandler}, {@link ChangeJobHandler},
 * {@link RunEvaluationHandler}, {@link EvidenceExplanation}).
 *
 * <p>In M1 default production mode, no business handlers are registered and endpoints return
 * HTTP 503 {@code NOT_IMPLEMENTED}. Scripted test handlers are registered ONLY when explicitly
 * opted in via {@code -Ddevcheck.test.handlers=enabled} or {@code DEV_CHECK_TEST_HANDLERS=enabled}.
 */
@ApplicationScoped
public class AnalysisHandlerRegistry {
    private final JobFaultInjector faultInjector = new JobFaultInjector();

    @Inject
    private Instance<DraftJobHandler> discoveredDraftHandlers;

    @Inject
    private Instance<ChangeJobHandler> discoveredChangeHandlers;

    @Inject
    private Instance<RunEvaluationHandler> discoveredRunHandlers;

    @Inject
    private Instance<EvidenceExplanation> discoveredExplanations;

    private volatile AnalysisHandler<DraftJobHandler.Input, DraftJobHandler.Candidate> programmaticDraftHandler;
    private volatile AnalysisHandler<ChangeJobHandler.Input, ChangeJobHandler.Candidate> programmaticChangeHandler;
    private volatile RunEvaluationHandler programmaticRunHandler;
    private volatile EvidenceExplanation programmaticExplanation;

    public AnalysisHandlerRegistry() {
    }

    @PostConstruct
    public void initialize() {
        if (ServerConfig.testHandlersEnabled()) {
            enableScriptedTestHandlers();
        } else if (!ServerConfig.runHandlerDisabled()) {
            // DEV-005: deterministic run evaluation is part of the production deployment.
            // Only an explicitly isolated deployment (devcheck.run.disabled) keeps the 503 guard.
            registerRunEvaluationHandler(new CoreRunEvaluationAdapter());
        }
    }

    public void enableScriptedTestHandlers() {
        if (this.programmaticDraftHandler == null) {
            this.programmaticDraftHandler = ScriptedTestHandlers.createDraftHandler(faultInjector);
        }
        if (this.programmaticChangeHandler == null) {
            this.programmaticChangeHandler = ScriptedTestHandlers.createChangeHandler(faultInjector);
        }
        if (this.programmaticRunHandler == null) {
            this.programmaticRunHandler = ScriptedTestHandlers.createRunEvaluationHandler();
        }
    }

    public void clearAllProgrammaticHandlers() {
        this.programmaticDraftHandler = null;
        this.programmaticChangeHandler = null;
        this.programmaticRunHandler = null;
        this.programmaticExplanation = null;
        this.faultInjector.reset();
    }

    public void registerDraftHandler(AnalysisHandler<DraftJobHandler.Input, DraftJobHandler.Candidate> handler) {
        this.programmaticDraftHandler = handler;
    }

    public void registerChangeHandler(AnalysisHandler<ChangeJobHandler.Input, ChangeJobHandler.Candidate> handler) {
        this.programmaticChangeHandler = handler;
    }

    public void registerRunEvaluationHandler(RunEvaluationHandler handler) {
        this.programmaticRunHandler = handler;
    }

    public void registerEvidenceExplanation(EvidenceExplanation explanation) {
        this.programmaticExplanation = explanation;
    }

    public Optional<AnalysisHandler<DraftJobHandler.Input, DraftJobHandler.Candidate>> draftHandler() {
        if (programmaticDraftHandler != null) {
            return Optional.of(programmaticDraftHandler);
        }
        if (discoveredDraftHandlers != null && !discoveredDraftHandlers.isUnsatisfied()) {
            return Optional.of(discoveredDraftHandlers.get());
        }
        return Optional.empty();
    }

    public Optional<AnalysisHandler<ChangeJobHandler.Input, ChangeJobHandler.Candidate>> changeHandler() {
        if (programmaticChangeHandler != null) {
            return Optional.of(programmaticChangeHandler);
        }
        if (Boolean.getBoolean("devcheck.change.disabled")) return Optional.empty();
        if (discoveredChangeHandlers != null && !discoveredChangeHandlers.isUnsatisfied()) {
            return Optional.of(discoveredChangeHandlers.get());
        }
        return Optional.empty();
    }

    public Optional<RunEvaluationHandler> runEvaluationHandler() {
        if (programmaticRunHandler != null) {
            return Optional.of(programmaticRunHandler);
        }
        if (discoveredRunHandlers != null && !discoveredRunHandlers.isUnsatisfied()) {
            return Optional.of(discoveredRunHandlers.get());
        }
        return Optional.empty();
    }

    public Optional<EvidenceExplanation> evidenceExplanation() {
        if (programmaticExplanation != null) {
            return Optional.of(programmaticExplanation);
        }
        if (discoveredExplanations != null && !discoveredExplanations.isUnsatisfied()) {
            return Optional.of(discoveredExplanations.get());
        }
        return Optional.empty();
    }

    public JobFaultInjector faultInjector() {
        return faultInjector;
    }
}
