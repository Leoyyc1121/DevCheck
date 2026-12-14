package edu.devcheck.server.job;

import edu.devcheck.contracts.AnalysisHandler;
import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.DraftJobDto;
import edu.devcheck.server.dto.ApiDtos.JobDto;
import edu.devcheck.server.repository.AnalysisJobRepository;
import edu.devcheck.server.spi.AnalysisHandlerRegistry;
import edu.devcheck.server.spi.ChangeJobHandler;
import edu.devcheck.server.spi.DraftJobHandler;
import edu.devcheck.server.spi.ScriptedTestHandlers;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.HashingAndSanitizer;
import edu.devcheck.server.support.ServerConfig;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import jakarta.enterprise.concurrent.ManagedThreadFactory;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded asynchronous job scheduler enforcing maximum active concurrency, strict deadlines,
 * non-transactional external handler execution, and single short-transaction atomic completion.
 */
@ApplicationScoped
public class JobExecutionCoordinator {
    private static final AtomicInteger THREAD_SEQ = new AtomicInteger(1);

    @Resource
    private ManagedThreadFactory managedThreadFactory;

    private AnalysisJobRepository jobRepository;
    private AnalysisHandlerRegistry handlerRegistry;

    private int maxConcurrency;
    private long defaultTimeoutMs;
    private int maxQueueSize;
    private ExecutorService dispatcherPool;
    private volatile ExecutorService handlerCallPool;
    private final AtomicInteger activeRunningCount = new AtomicInteger(0);
    private final AtomicInteger peakRunningCount = new AtomicInteger(0);

    protected JobExecutionCoordinator() {
    }

    @Inject
    public JobExecutionCoordinator(AnalysisJobRepository jobRepository,
                                   AnalysisHandlerRegistry handlerRegistry) {
        this(jobRepository,
                handlerRegistry,
                ServerConfig.jobMaxConcurrency(),
                ServerConfig.jobTimeoutMs(),
                ServerConfig.jobMaxQueueSize());
    }

    public JobExecutionCoordinator(AnalysisJobRepository jobRepository,
                                   AnalysisHandlerRegistry handlerRegistry,
                                   int maxConcurrency,
                                   long defaultTimeoutMs,
                                   int maxQueueSize) {
        this.jobRepository = jobRepository;
        this.handlerRegistry = handlerRegistry;
        this.maxConcurrency = Math.max(1, maxConcurrency);
        this.defaultTimeoutMs = Math.max(50L, defaultTimeoutMs);
        this.maxQueueSize = Math.max(1, maxQueueSize);
    }

    @PostConstruct
    public synchronized void start() {
        if (dispatcherPool != null) {
            return;
        }
        if (maxConcurrency <= 0) {
            maxConcurrency = ServerConfig.jobMaxConcurrency();
            defaultTimeoutMs = ServerConfig.jobTimeoutMs();
            maxQueueSize = ServerConfig.jobMaxQueueSize();
        }
        ThreadFactory workerFactory = createThreadFactory("devcheck-job-worker-");
        ThreadFactory callFactory = createThreadFactory("devcheck-handler-call-");
        this.dispatcherPool = new ThreadPoolExecutor(
                maxConcurrency,
                maxConcurrency,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(maxQueueSize),
                workerFactory);
        this.handlerCallPool = Executors.newFixedThreadPool(maxConcurrency, callFactory);
    }

    @PreDestroy
    public synchronized void shutdown() {
        if (dispatcherPool != null) {
            dispatcherPool.shutdownNow();
            dispatcherPool = null;
        }
        if (handlerCallPool != null) {
            handlerCallPool.shutdownNow();
            handlerCallPool = null;
        }
    }

    public int maxConcurrency() {
        return maxConcurrency;
    }

    public long defaultTimeoutMs() {
        return defaultTimeoutMs;
    }

    public int peakRunningCount() {
        return peakRunningCount.get();
    }

    public JobDto submitDraftJob(String projectId, DraftJobDto request, Map<String, String> metadata) {
        return submitDraftJob(projectId, request, metadata, null);
    }

    public JobDto submitDraftJob(String projectId, DraftJobDto request, Map<String, String> metadata,
                                 DraftJobHandler authorized) {
        ensureStarted();
        Map<String, String> safeMeta = metadata == null ? Map.of() : Map.copyOf(metadata);
        Optional<AnalysisHandler<DraftJobHandler.Input, DraftJobHandler.Candidate>> handlerOpt =
                authorized == null ? handlerRegistry.draftHandler() : Optional.of(authorized);

        AnalysisJobRepository.DraftSubmissionOutcome outcome =
                jobRepository.createOrGetDraftJobInShortTx(projectId, request, handlerOpt.isPresent());
        if (!outcome.newlyCreated()) {
            return outcome.job();
        }

        AnalysisHandler<DraftJobHandler.Input, DraftJobHandler.Candidate> handler = handlerOpt.orElseThrow(
                () -> DevCheckApiException.notImplemented("Draft analysis handler is not registered"));
        String jobId = outcome.job().jobId();
        long timeoutMs = resolveEffectiveTimeoutMs(safeMeta);
        DraftJobHandler.Input handlerInput = new DraftJobHandler.Input(
                outcome.project(),
                outcome.criterion(),
                outcome.snapshot(),
                request,
                safeMeta);

        enqueueOrFail(jobId, () -> executeDraftJob(jobId, projectId, request, handler, handlerInput, timeoutMs));
        return outcome.job();
    }

    public JobDto submitChangeJob(String projectId, ChangeJobDto request, Map<String, String> metadata) {
        return submitChangeJob(projectId, request, metadata, null);
    }

    public JobDto submitChangeJob(String projectId, ChangeJobDto request, Map<String, String> metadata,
                                  ChangeJobHandler authorized) {
        ensureStarted();
        Map<String, String> safeMeta = metadata == null ? Map.of() : Map.copyOf(metadata);
        Optional<AnalysisHandler<ChangeJobHandler.Input, ChangeJobHandler.Candidate>> handlerOpt =
                authorized == null ? handlerRegistry.changeHandler() : Optional.of(authorized);

        AnalysisJobRepository.ChangeSubmissionOutcome outcome =
                jobRepository.createOrGetChangeJobInShortTx(projectId, request, handlerOpt.isPresent());
        if (!outcome.newlyCreated()) {
            return outcome.job();
        }

        AnalysisHandler<ChangeJobHandler.Input, ChangeJobHandler.Candidate> handler = handlerOpt.orElseThrow(
                () -> DevCheckApiException.notImplemented("Change analysis handler is not registered"));
        String jobId = outcome.job().jobId();
        long timeoutMs = resolveEffectiveTimeoutMs(safeMeta);
        ChangeJobHandler.Input handlerInput = new ChangeJobHandler.Input(
                outcome.project(),
                request,
                outcome.criteria(),
                safeMeta);

        enqueueOrFail(jobId, () -> executeChangeJob(jobId, projectId, request, handler, handlerInput, timeoutMs));
        return outcome.job();
    }

    public JobDto getJob(String jobId) {
        return jobRepository.getJob(jobId);
    }

    private void enqueueOrFail(String jobId, Runnable task) {
        try {
            dispatcherPool.execute(task);
        } catch (RejectedExecutionException e) {
            jobRepository.completeFailureInShortTx(jobId, "QUEUE_FULL", "Bounded analysis job queue is full");
            throw new DevCheckApiException(503, "QUEUE_FULL", "Analysis job queue capacity exceeded");
        }
    }

    private void executeDraftJob(String jobId,
                                 String projectId,
                                 DraftJobDto request,
                                 AnalysisHandler<DraftJobHandler.Input, DraftJobHandler.Candidate> handler,
                                 DraftJobHandler.Input handlerInput,
                                 long timeoutMs) {
        Optional<Instant> deadlineOpt = jobRepository.markRunningInShortTx(jobId, timeoutMs);
        if (deadlineOpt.isEmpty()) {
            return;
        }
        Instant deadline = deadlineOpt.get();

        DraftJobHandler.Candidate candidate = invokeHandlerOutsideTx(
                jobId,
                deadline,
                timeoutMs,
                () -> handler.analyze(new AnalysisHandler.Request<>(projectId, jobId, deadline, handlerInput)));
        if (candidate == null) {
            return;
        }

        try {
            jobRepository.completeDraftSuccessInShortTx(
                    jobId,
                    request.snapshotId(),
                    request.acId(),
                    request.revision(),
                    candidate,
                    handlerRegistry.faultInjector());
        } catch (RuntimeException rollbackEx) {
            jobRepository.markRolledBackFailureWithoutAuditInShortTx(
                    jobId,
                    "Atomic completion transaction rolled back: "
                            + HashingAndSanitizer.sanitizeText(rollbackEx.getMessage()));
        }
    }

    private void executeChangeJob(String jobId,
                                  String projectId,
                                  ChangeJobDto request,
                                  AnalysisHandler<ChangeJobHandler.Input, ChangeJobHandler.Candidate> handler,
                                  ChangeJobHandler.Input handlerInput,
                                  long timeoutMs) {
        Optional<Instant> deadlineOpt = jobRepository.markRunningInShortTx(jobId, timeoutMs);
        if (deadlineOpt.isEmpty()) {
            return;
        }
        Instant deadline = deadlineOpt.get();

        ChangeJobHandler.Candidate candidate = invokeHandlerOutsideTx(
                jobId,
                deadline,
                timeoutMs,
                () -> handler.analyze(new AnalysisHandler.Request<>(projectId, jobId, deadline, handlerInput)));
        if (candidate == null) {
            return;
        }

        try {
            jobRepository.completeChangeSuccessInShortTx(
                    jobId,
                    request.baselineCommitSha(),
                    request.workingTreeSnapshotId(),
                    candidate,
                    handlerRegistry.faultInjector());
        } catch (RuntimeException rollbackEx) {
            jobRepository.markRolledBackFailureWithoutAuditInShortTx(
                    jobId,
                    "Atomic completion transaction rolled back: "
                            + HashingAndSanitizer.sanitizeText(rollbackEx.getMessage()));
        }
    }

    private <O> O invokeHandlerOutsideTx(String jobId,
                                         Instant deadline,
                                         long timeoutMs,
                                         Callable<O> invocation) {
        CountDownLatch callExited = new CountDownLatch(1);
        FutureTask<O> future = new FutureTask<>(() -> {
            int currentActive = activeRunningCount.incrementAndGet();
            peakRunningCount.accumulateAndGet(currentActive, Math::max);
            try {
                return invocation.call();
            } finally {
                activeRunningCount.decrementAndGet();
            }
        });
        ExecutorService callPool = handlerCallPool;
        try {
            if (callPool == null) {
                throw new RejectedExecutionException("Analysis job handler pool is stopped");
            }
            callPool.execute(() -> {
                try {
                    future.run();
                } finally {
                    callExited.countDown();
                }
            });
        } catch (RejectedExecutionException e) {
            jobRepository.completeTimeoutInShortTx(jobId, "Analysis job interrupted by server shutdown");
            return null;
        }

        try {
            long remainingMs = Duration.between(Instant.now(), deadline).toMillis();
            O output = future.get(remainingMs, TimeUnit.MILLISECONDS);
            if (!Instant.now().isBefore(deadline)) {
                throw new TimeoutException();
            }
            if (output == null) {
                jobRepository.completeFailureInShortTx(jobId, "INVALID_DRAFT", "Handler returned null result");
                return null;
            }
            return output;
        } catch (TimeoutException e) {
            future.cancel(true);
            jobRepository.completeTimeoutInShortTx(
                    jobId, "Analysis job timed out after " + timeoutMs + " ms");
            return null;
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            jobRepository.completeTimeoutInShortTx(jobId, "Analysis job interrupted");
            return null;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof TimeoutException) {
                jobRepository.completeTimeoutInShortTx(jobId,"Model request timed out");
                return null;
            }
            String code = (cause instanceof DevCheckApiException apiEx) ? apiEx.code() : "ANALYSIS_FAILED";
            jobRepository.completeFailureInShortTx(
                    jobId,
                    code,
                    HashingAndSanitizer.sanitizeText(cause.getMessage()));
            return null;
        } finally {
            // Cancelling a Future completes it before a handler that ignores interruption exits.
            // Keep the dispatcher slot occupied until that handler actually returns.
            try {
                callExited.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private long resolveEffectiveTimeoutMs(Map<String, String> metadata) {
        if (ServerConfig.testHandlersEnabled()) {
            String override = metadata.get(ScriptedTestHandlers.HEADER_TIMEOUT_MS);
            if (override != null && !override.isBlank()) {
                try {
                    return Math.max(50L, Long.parseLong(override.trim()));
                } catch (NumberFormatException ignored) {
                    // fall back to configured default
                }
            }
        }
        return defaultTimeoutMs;
    }

    private synchronized void ensureStarted() {
        if (dispatcherPool == null) {
            start();
        }
    }

    private ThreadFactory createThreadFactory(String prefix) {
        ManagedThreadFactory containerFactory = this.managedThreadFactory;
        if (containerFactory != null) {
            return runnable -> {
                Thread t = containerFactory.newThread(runnable);
                t.setName(prefix + THREAD_SEQ.getAndIncrement());
                return t;
            };
        }
        return runnable -> {
            Thread t = new Thread(runnable, prefix + THREAD_SEQ.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
    }
}
