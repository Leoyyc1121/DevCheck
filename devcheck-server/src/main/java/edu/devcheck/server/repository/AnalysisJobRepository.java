package edu.devcheck.server.repository;

import edu.devcheck.contracts.DevCheckStates.JobStatus;
import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.ChangeReportDto;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.DraftDto;
import edu.devcheck.server.dto.ApiDtos.DraftJobDto;
import edu.devcheck.server.dto.ApiDtos.ErrorDto;
import edu.devcheck.server.dto.ApiDtos.JobDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.entity.AcceptanceCriterionEntity;
import edu.devcheck.server.entity.AnalysisJobEntity;
import edu.devcheck.server.entity.ChangeReportEntity;
import edu.devcheck.server.entity.ProjectEntity;
import edu.devcheck.server.entity.SourceSnapshotEntity;
import edu.devcheck.server.entity.TestDraftEntity;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.spi.ChangeJobHandler;
import edu.devcheck.server.spi.DraftJobHandler;
import edu.devcheck.server.spi.JobFaultInjector;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.DevCheckJson;
import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Optional;

/**
 * Public repository and short-transaction coordinator for {@link AnalysisJobEntity}.
 * Ensures job creation, state transitions, and atomic result + {@code AuditEvent} completion
 * execute in isolated short transactions while external handlers run completely outside transactions.
 */
@ApplicationScoped
public class AnalysisJobRepository {
    public static final String KIND_DRAFT = "DRAFT";
    public static final String KIND_CHANGE = "CHANGE";

    public record DraftSubmissionOutcome(
            JobDto job,
            boolean newlyCreated,
            ProjectDto project,
            CriterionDto criterion,
            SnapshotDto snapshot) {
    }

    public record ChangeSubmissionOutcome(
            JobDto job,
            boolean newlyCreated,
            ProjectDto project,
            List<CriterionDto> criteria) {
    }

    private TransactionRunner tx;
    private TestDraftRepository testDraftRepository;
    private ChangeReportRepository changeReportRepository;
    private AuditEventRepository auditEventRepository;

    protected AnalysisJobRepository() {
    }

    @Inject
    public AnalysisJobRepository(TransactionRunner tx,
                                 TestDraftRepository testDraftRepository,
                                 ChangeReportRepository changeReportRepository,
                                 AuditEventRepository auditEventRepository) {
        this.tx = tx;
        this.testDraftRepository = testDraftRepository;
        this.changeReportRepository = changeReportRepository;
        this.auditEventRepository = auditEventRepository;
    }

    public DraftSubmissionOutcome createOrGetDraftJobInShortTx(String projectId,
                                                               DraftJobDto request,
                                                               boolean handlerRegistered) {
        String payloadJson = DevCheckJson.toJson(request);
        String fingerprint = HashingAndSanitizer.sha256Hex(
                request.snapshotId() + "|" + request.acId() + "|" + request.revision());

        return tx.inNewTx(em -> {
            ProjectEntity project = ProjectRepository.requireProject(em, projectId, LockModeType.PESSIMISTIC_WRITE);

            Optional<AnalysisJobEntity> existingOpt = findByIdempotencyKeyInTx(
                    em, projectId, KIND_DRAFT, request.idempotencyKey());
            if (existingOpt.isPresent()) {
                AnalysisJobEntity existing = existingOpt.get();
                if (!existing.getRequestFingerprint().equals(fingerprint)) {
                    throw DevCheckApiException.snapshotConflict(
                            "Idempotency key '" + request.idempotencyKey()
                                    + "' already used with different draft job parameters");
                }
                return new DraftSubmissionOutcome(toJobDtoInTx(em, existing), false, null, null, null);
            }

            SourceSnapshotEntity snapshot = em.find(SourceSnapshotEntity.class, request.snapshotId());
            if (snapshot == null || !snapshot.getProjectId().equals(projectId)) {
                throw DevCheckApiException.snapshotConflict(
                        "Snapshot '" + request.snapshotId() + "' does not exist in project " + projectId);
            }

            Integer latestRev = ProjectRepository.findMaxRevisionInTx(em, projectId, request.acId());
            Optional<AcceptanceCriterionEntity> criterionOpt = ProjectRepository.findCriterionExactInTx(
                    em, projectId, request.acId(), request.revision());
            if (criterionOpt.isEmpty() || latestRev == null || request.revision() != latestRev) {
                throw DevCheckApiException.snapshotConflict(
                        "Criterion '" + request.acId() + "' revision " + request.revision()
                                + " is missing or superseded");
            }

            if (!handlerRegistered) {
                throw DevCheckApiException.notImplemented("Draft analysis handler is not registered");
            }

            AnalysisJobEntity created = new AnalysisJobEntity(
                    HashingAndSanitizer.newId("job-draft"),
                    projectId,
                    KIND_DRAFT,
                    request.idempotencyKey(),
                    fingerprint,
                    payloadJson,
                    JobStatus.QUEUED.name(),
                    Instant.now());
            em.persist(created);
            em.flush();
            return new DraftSubmissionOutcome(
                    toJobDtoInTx(em, created),
                    true,
                    ProjectRepository.toProjectDto(project),
                    ProjectRepository.toCriterionDto(criterionOpt.get()),
                    ProjectRepository.toSnapshotDto(snapshot));
        });
    }

    public ChangeSubmissionOutcome createOrGetChangeJobInShortTx(String projectId,
                                                                 ChangeJobDto request,
                                                                 boolean handlerRegistered) {
        String payloadJson = DevCheckJson.toJson(request);
        ChangeJobDto canonicalWithoutKey = new ChangeJobDto(
                request.baselineCommitSha(),
                request.workingTreeSnapshotId(),
                "",
                request.changes(),
                request.impacts(),
                request.sources(),
                request.criteria());
        String fingerprint = HashingAndSanitizer.sha256Hex(DevCheckJson.toJson(canonicalWithoutKey));

        return tx.inNewTx(em -> {
            ProjectEntity project = ProjectRepository.requireProject(em, projectId, LockModeType.PESSIMISTIC_WRITE);

            Optional<AnalysisJobEntity> existingOpt = findByIdempotencyKeyInTx(
                    em, projectId, KIND_CHANGE, request.idempotencyKey());
            if (existingOpt.isPresent()) {
                AnalysisJobEntity existing = existingOpt.get();
                if (!existing.getRequestFingerprint().equals(fingerprint)) {
                    throw DevCheckApiException.snapshotConflict(
                            "Idempotency key '" + request.idempotencyKey()
                                    + "' already used with different change job parameters");
                }
                return new ChangeSubmissionOutcome(toJobDtoInTx(em, existing), false, null, List.of());
            }

            edu.devcheck.server.spi.ChangeAnalysis.validate(request);
            Set<String> sources = new HashSet<>();
            for (var source : request.sources()) {
                if (!sources.add(source.sourceId())) {
                    throw DevCheckApiException.invalidInput("Duplicate change source ID");
                }
            }
            if (request.changes().stream().anyMatch(change -> !sources.containsAll(change.sourceRefs()))
                    || request.impacts().stream().anyMatch(impact -> !sources.containsAll(impact.sourceRefs()))) {
                throw DevCheckApiException.invalidInput("Change references an unknown source");
            }
            List<CriterionDto> criteria = request.criteria().stream()
                    .map(ref -> ProjectRepository.findCriterionExactInTx(em, projectId, ref.acId(), ref.revision())
                            .map(ProjectRepository::toCriterionDto)
                            .orElseThrow(() -> DevCheckApiException.snapshotConflict("Unknown change criterion revision")))
                    .toList();
            if (!handlerRegistered) {
                throw DevCheckApiException.notImplemented("Change analysis handler is not registered");
            }

            AnalysisJobEntity created = new AnalysisJobEntity(
                    HashingAndSanitizer.newId("job-change"),
                    projectId,
                    KIND_CHANGE,
                    request.idempotencyKey(),
                    fingerprint,
                    payloadJson,
                    JobStatus.QUEUED.name(),
                    Instant.now());
            em.persist(created);
            em.flush();
            return new ChangeSubmissionOutcome(
                    toJobDtoInTx(em, created),
                    true,
                    ProjectRepository.toProjectDto(project), criteria);
        });
    }

    public Optional<Instant> markRunningInShortTx(String jobId, long timeoutMs) {
        return tx.inNewTx(em -> {
            AnalysisJobEntity job = em.find(AnalysisJobEntity.class, jobId);
            if (job == null || !JobStatus.QUEUED.name().equals(job.getStatus())) {
                return Optional.empty();
            }
            Instant started = Instant.now();
            Instant deadline = started.plusMillis(timeoutMs);
            job.markRunning(started, deadline);
            em.flush();
            return Optional.of(deadline);
        });
    }

    /**
     * Atomically writes TestDraft + AnalysisJob(SUCCEEDED) + AuditEvent in ONE short transaction.
     * If faultInjector triggers or any persistence error occurs, the entire transaction rolls back.
     */
    public DraftDto completeDraftSuccessInShortTx(String jobId,
                                                  String snapshotId,
                                                  String acId,
                                                  int acRevision,
                                                  DraftJobHandler.Candidate candidate,
                                                  JobFaultInjector faultInjector) {
        return tx.inNewTx(em -> {
            AnalysisJobEntity job = em.find(AnalysisJobEntity.class, jobId);
            if (job == null) {
                throw new IllegalStateException("Job not found: " + jobId);
            }
            TestDraftEntity draft = testDraftRepository.persistInCurrentTx(
                    em, job.getProjectId(), jobId, snapshotId, acId, acRevision, candidate);
            job.markDraftSucceeded(draft.getId(), Instant.now());
            em.flush();

            if (faultInjector != null) {
                faultInjector.checkBeforeAudit(jobId, job.getIdempotencyKey());
            }

            auditEventRepository.persistInCurrentTx(
                    em,
                    job.getProjectId(),
                    jobId,
                    "DRAFT_JOB_SUCCEEDED",
                    "draftId=" + draft.getId() + ", acId=" + acId + "@" + acRevision);
            em.flush();

            if (faultInjector != null) {
                faultInjector.checkAfterAudit(jobId, job.getIdempotencyKey());
            }
            return TestDraftRepository.toDraftDto(draft);
        });
    }

    /**
     * Atomically writes ChangeReport + AnalysisJob(SUCCEEDED) + AuditEvent in ONE short transaction.
     * If faultInjector triggers or any persistence error occurs, the entire transaction rolls back.
     */
    public ChangeReportDto completeChangeSuccessInShortTx(String jobId,
                                                          String baselineCommitSha,
                                                          String workingTreeSnapshotId,
                                                          ChangeJobHandler.Candidate candidate,
                                                          JobFaultInjector faultInjector) {
        return tx.inNewTx(em -> {
            AnalysisJobEntity job = em.find(AnalysisJobEntity.class, jobId, LockModeType.PESSIMISTIC_WRITE);
            if (job == null) {
                throw new IllegalStateException("Job not found: " + jobId);
            }
            // The handler can finish on time while this transaction waits for the job lock.
            if (!JobStatus.RUNNING.name().equals(job.getStatus())) return null;
            Instant now = Instant.now();
            if (!now.isBefore(job.getDeadlineAt())) {
                String reason = "Change job deadline elapsed";
                job.markTimeout("MODEL_TIMEOUT", reason, jobId, now);
                auditEventRepository.persistInCurrentTx(em, job.getProjectId(), jobId,
                        job.getJobType() + "_JOB_TIMEOUT", reason);
                return null;
            }
            ChangeReportEntity report = changeReportRepository.persistInCurrentTx(
                    em, job.getProjectId(), jobId, baselineCommitSha, workingTreeSnapshotId, candidate);
            job.markChangeReportSucceeded(report.getId(), Instant.now());
            em.flush();

            if (faultInjector != null) {
                faultInjector.checkBeforeAudit(jobId, job.getIdempotencyKey());
            }

            auditEventRepository.persistInCurrentTx(
                    em,
                    job.getProjectId(),
                    jobId,
                    "CHANGE_JOB_SUCCEEDED",
                    "reportId=" + report.getId() + ", baseline=" + baselineCommitSha);
            em.flush();

            if (faultInjector != null) {
                faultInjector.checkAfterAudit(jobId, job.getIdempotencyKey());
            }
            return ChangeReportRepository.toChangeReportDto(report, job);
        });
    }

    public void completeTimeoutInShortTx(String jobId, String message) {
        String sanitized = HashingAndSanitizer.sanitizeText(message);
        tx.runInNewTx(em -> {
            AnalysisJobEntity job = em.find(AnalysisJobEntity.class, jobId);
            if (job == null) {
                return;
            }
            job.markTimeout("MODEL_TIMEOUT", sanitized, jobId, Instant.now());
            auditEventRepository.persistInCurrentTx(
                    em, job.getProjectId(), jobId, job.getJobType() + "_JOB_TIMEOUT", sanitized);
            em.flush();
        });
    }

    public void completeFailureInShortTx(String jobId, String errorCode, String message) {
        String sanitized = HashingAndSanitizer.sanitizeText(message);
        tx.runInNewTx(em -> {
            AnalysisJobEntity job = em.find(AnalysisJobEntity.class, jobId);
            if (job == null) {
                return;
            }
            job.markFailed(errorCode, sanitized, jobId, Instant.now());
            auditEventRepository.persistInCurrentTx(
                    em, job.getProjectId(), jobId, job.getJobType() + "_JOB_FAILED",
                    "code=" + errorCode + ", msg=" + sanitized);
            em.flush();
        });
    }

    /**
     * Marks a job as FAILED after its completion transaction rolled back, intentionally writing
     * zero result rows and zero AuditEvent rows so rollback postconditions remain clean.
     */
    public void markRolledBackFailureWithoutAuditInShortTx(String jobId, String message) {
        String sanitized = HashingAndSanitizer.sanitizeText(message);
        tx.runInNewTx(em -> {
            AnalysisJobEntity job = em.find(AnalysisJobEntity.class, jobId);
            if (job == null) {
                return;
            }
            job.markFailed("TRANSACTION_ROLLED_BACK", sanitized, jobId, Instant.now());
            em.flush();
        });
    }

    public int failInterruptedInFlightJobsOnStartup() {
        return tx.inNewTx(em -> {
            List<AnalysisJobEntity> inFlight = em.createQuery(
                            "SELECT j FROM AnalysisJobEntity j WHERE j.status IN (:s1, :s2)",
                            AnalysisJobEntity.class)
                    .setParameter("s1", JobStatus.QUEUED.name())
                    .setParameter("s2", JobStatus.RUNNING.name())
                    .getResultList();
            Instant now = Instant.now();
            for (AnalysisJobEntity job : inFlight) {
                job.markFailed("SERVER_RESTARTED", "Job interrupted by server restart", job.getId(), now);
            }
            em.flush();
            return inFlight.size();
        });
    }

    public JobDto getJob(String jobId) {
        return tx.inRequiredTx(em -> {
            AnalysisJobEntity job = em.find(AnalysisJobEntity.class, jobId);
            if (job == null) {
                throw DevCheckApiException.notFound("Job not found: " + jobId);
            }
            return toJobDtoInTx(em, job);
        });
    }

    public Optional<AnalysisJobEntity> findEntityById(String jobId) {
        return tx.inRequiredTx(em -> Optional.ofNullable(em.find(AnalysisJobEntity.class, jobId)));
    }

    private Optional<AnalysisJobEntity> findByIdempotencyKeyInTx(EntityManager em,
                                                                 String projectId,
                                                                 String jobType,
                                                                 String idempotencyKey) {
        List<AnalysisJobEntity> rows = em.createQuery(
                        "SELECT j FROM AnalysisJobEntity j "
                                + "WHERE j.projectId = :pid AND j.jobType = :jtype AND j.idempotencyKey = :ikey",
                        AnalysisJobEntity.class)
                .setParameter("pid", projectId)
                .setParameter("jtype", jobType)
                .setParameter("ikey", idempotencyKey)
                .getResultList();
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static JobDto toJobDtoInTx(EntityManager em, AnalysisJobEntity job) {
        DraftDto draftDto = null;
        if (job.getDraftId() != null) {
            TestDraftEntity draft = em.find(TestDraftEntity.class, job.getDraftId());
            if (draft != null) {
                draftDto = TestDraftRepository.toDraftDto(draft);
            }
        }
        ChangeReportDto changeReportDto = null;
        if (job.getChangeReportId() != null) {
            ChangeReportEntity report = em.find(ChangeReportEntity.class, job.getChangeReportId());
            if (report != null) {
                changeReportDto = ChangeReportRepository.toChangeReportDto(report, job);
            }
        }
        ErrorDto errorDto = null;
        if (job.getErrorCode() != null && job.getErrorMessage() != null) {
            String reqId = job.getErrorRequestId() != null ? job.getErrorRequestId() : job.getId();
            errorDto = new ErrorDto(job.getErrorCode(), job.getErrorMessage(), reqId);
        }
        return new JobDto(
                job.getId(),
                job.getStatus(),
                job.getJobType(),
                draftDto,
                changeReportDto,
                errorDto);
    }
}
