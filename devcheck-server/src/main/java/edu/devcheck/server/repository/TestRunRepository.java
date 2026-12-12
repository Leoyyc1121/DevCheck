package edu.devcheck.server.repository;

import edu.devcheck.contracts.EvidenceExplanation;
import edu.devcheck.server.dto.ApiDtos.AcceptanceReportDto;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.CriterionRefDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.ReportFileDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.entity.AcceptanceCriterionEntity;
import edu.devcheck.server.entity.AcceptanceMappingEntity;
import edu.devcheck.server.entity.AcceptanceReportEntity;
import edu.devcheck.server.entity.ProjectEntity;
import edu.devcheck.server.entity.SourceSnapshotEntity;
import edu.devcheck.server.entity.TestEvidenceEntity;
import edu.devcheck.server.entity.TestRunEntity;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.spi.AnalysisHandlerRegistry;
import edu.devcheck.server.spi.RunEvaluationHandler;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.DevCheckJson;
import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Public repository and evaluation port for {@link TestRunEntity} and {@link TestEvidenceEntity}.
 */
@ApplicationScoped
public class TestRunRepository {
    public static final int MAX_TOTAL_REPORT_BYTES = 10 * 1024 * 1024;

    private TransactionRunner tx;
    private AcceptanceReportRepository acceptanceReportRepository;
    private AuditEventRepository auditEventRepository;
    private AnalysisHandlerRegistry handlerRegistry;

    protected TestRunRepository() {
    }

    @Inject
    public TestRunRepository(TransactionRunner tx,
                             AcceptanceReportRepository acceptanceReportRepository,
                             AuditEventRepository auditEventRepository,
                             AnalysisHandlerRegistry handlerRegistry) {
        this.tx = tx;
        this.acceptanceReportRepository = acceptanceReportRepository;
        this.auditEventRepository = auditEventRepository;
        this.handlerRegistry = handlerRegistry;
    }

    public List<AcceptanceReportDto> submitRun(String projectId, TestRunDto input) {
        long totalXmlBytes = 0L;
        for (ReportFileDto report : input.reports()) {
            totalXmlBytes += report.xml().getBytes(StandardCharsets.UTF_8).length;
            if (totalXmlBytes > MAX_TOTAL_REPORT_BYTES) {
                throw DevCheckApiException.invalidInput("Total report XML payload exceeds 10 MiB limit");
            }
        }

        String fingerprint = HashingAndSanitizer.sha256Hex(DevCheckJson.toJson(input));

        // Phase 1: Validate project, idempotency, snapshot, and referenced criteria in a short read transaction
        record ValidatedRunContext(
                List<AcceptanceReportDto> existingReports,
                ProjectDto project,
                SnapshotDto snapshot,
                List<CriterionDto> criteria,
                List<MappingDto> mappings) {
        }

        ValidatedRunContext ctx = tx.inRequiredTx(em -> {
            ProjectEntity project = ProjectRepository.requireProject(em, projectId, LockModeType.NONE);
            TestRunEntity existingRun = em.find(TestRunEntity.class, input.runId());
            if (existingRun != null) {
                if (!existingRun.getProjectId().equals(projectId)
                        || !existingRun.getRequestFingerprint().equals(fingerprint)) {
                    throw DevCheckApiException.snapshotConflict(
                            "Run ID '" + input.runId() + "' already exists with conflicting payload");
                }
                List<AcceptanceReportDto> existing = em.createQuery(
                                "SELECT r FROM AcceptanceReportEntity r WHERE r.projectId = :pid AND r.runId = :rid "
                                        + "ORDER BY r.createdAt ASC, r.acId ASC, r.acRevision ASC",
                                AcceptanceReportEntity.class)
                        .setParameter("pid", projectId)
                        .setParameter("rid", input.runId())
                        .getResultList()
                        .stream()
                        .map(AcceptanceReportRepository::toAcceptanceReportDto)
                        .toList();
                return new ValidatedRunContext(existing, null, null, null, null);
            }

            SourceSnapshotEntity snapshot = em.find(SourceSnapshotEntity.class, input.snapshotId());
            if (snapshot == null || !snapshot.getProjectId().equals(projectId)) {
                throw DevCheckApiException.snapshotConflict(
                        "Snapshot '" + input.snapshotId() + "' does not exist in project " + projectId);
            }

            List<CriterionDto> criteria = new ArrayList<>();
            List<MappingDto> mappings = new ArrayList<>();
            for (CriterionRefDto ref : input.criteria()) {
                Optional<AcceptanceCriterionEntity> crit = ProjectRepository.findCriterionExactInTx(
                        em, projectId, ref.acId(), ref.revision());
                if (crit.isEmpty()) {
                    throw DevCheckApiException.snapshotConflict(
                            "Criterion '" + ref.acId() + "' at revision " + ref.revision() + " does not exist");
                }
                criteria.add(ProjectRepository.toCriterionDto(crit.get()));

                List<AcceptanceMappingEntity> mapRows = em.createQuery(
                                "SELECT m FROM AcceptanceMappingEntity m "
                                        + "WHERE m.projectId = :pid AND m.acId = :aid AND m.acRevision = :rev",
                                AcceptanceMappingEntity.class)
                        .setParameter("pid", projectId)
                        .setParameter("aid", ref.acId())
                        .setParameter("rev", ref.revision())
                        .getResultList();
                if (!mapRows.isEmpty()) {
                    mappings.add(ProjectRepository.toMappingDto(mapRows.get(0)));
                }
            }

            return new ValidatedRunContext(
                    null,
                    ProjectRepository.toProjectDto(project),
                    ProjectRepository.toSnapshotDto(snapshot),
                    criteria,
                    mappings);
        });

        if (ctx.existingReports() != null) {
            return ctx.existingReports();
        }

        RunEvaluationHandler handler = handlerRegistry.runEvaluationHandler()
                .orElseThrow(() -> DevCheckApiException.notImplemented(
                        "Run evaluation handler is not registered in this deployment"));
        EvidenceExplanation explanationProvider = handlerRegistry.evidenceExplanation().orElse(null);

        // Phase 2: Evaluate outside any DB transaction (explanation provider may invoke external LLM in M2)
        RunEvaluationHandler.Output evaluated;
        try {
            evaluated = handler.evaluate(new RunEvaluationHandler.Input(
                    ctx.project(),
                    ctx.snapshot(),
                    ctx.criteria(),
                    ctx.mappings(),
                    input,
                    explanationProvider));
        } catch (DevCheckApiException e) {
            throw e;
        } catch (Exception e) {
            throw DevCheckApiException.invalidInput(
                    "Run evaluation failed: " + HashingAndSanitizer.sanitizeText(e.getMessage()));
        }

        // Phase 3: Commit TestRun + TestEvidence + AcceptanceReport + AuditEvent atomically in one short transaction
        return tx.inNewTx(em -> {
            ProjectRepository.requireProject(em, projectId, LockModeType.PESSIMISTIC_WRITE);
            TestRunEntity concurrent = em.find(TestRunEntity.class, input.runId());
            if (concurrent != null) {
                if (!concurrent.getProjectId().equals(projectId)
                        || !concurrent.getRequestFingerprint().equals(fingerprint)) {
                    throw DevCheckApiException.snapshotConflict(
                            "Run ID '" + input.runId() + "' already exists with conflicting payload");
                }
                return em.createQuery(
                                "SELECT r FROM AcceptanceReportEntity r WHERE r.projectId = :pid AND r.runId = :rid "
                                        + "ORDER BY r.createdAt ASC, r.acId ASC, r.acRevision ASC",
                                AcceptanceReportEntity.class)
                        .setParameter("pid", projectId)
                        .setParameter("rid", input.runId())
                        .getResultList()
                        .stream()
                        .map(AcceptanceReportRepository::toAcceptanceReportDto)
                        .toList();
            }

            Instant now = Instant.now();
            TestRunEntity runEntity = new TestRunEntity(
                    input.runId(),
                    projectId,
                    input.snapshotId(),
                    input.testSuiteHash(),
                    input.sourceHashBefore(),
                    input.sourceHashAfter(),
                    input.testHashBefore(),
                    input.testHashAfter(),
                    input.complete(),
                    input.exitCode(),
                    input.runStatus(),
                    DevCheckJson.toJson(input.criteria()),
                    fingerprint,
                    now,
                    now,
                    now);
            em.persist(runEntity);

            for (RunEvaluationHandler.EvidenceRecord ev : evaluated.evidences()) {
                TestEvidenceEntity evidenceEntity = new TestEvidenceEntity(
                        ev.evidenceId(),
                        projectId,
                        input.runId(),
                        ev.relativeReportPath(),
                        ev.reportHash(),
                        ev.testcaseKey(),
                        ev.rawXml(),
                        ev.parseStatus(),
                        now);
                em.persist(evidenceEntity);
            }

            List<AcceptanceReportDto> savedReports = new ArrayList<>();
            for (RunEvaluationHandler.EvaluatedReport rep : evaluated.reports()) {
                AcceptanceReportEntity reportEntity = acceptanceReportRepository.persistInCurrentTx(
                        em, projectId, input.runId(), input.snapshotId(), rep);
                savedReports.add(AcceptanceReportRepository.toAcceptanceReportDto(reportEntity));
            }

            auditEventRepository.persistInCurrentTx(
                    em,
                    projectId,
                    null,
                    "TEST_RUN_EVALUATED",
                    "runId=" + input.runId() + ", reports=" + savedReports.size());
            em.flush();
            return savedReports;
        });
    }

    public Optional<TestRunEntity> findRunById(String runId) {
        return tx.inRequiredTx(em -> Optional.ofNullable(em.find(TestRunEntity.class, runId)));
    }

    public List<TestEvidenceEntity> findEvidencesByRunId(String runId) {
        return tx.inRequiredTx(em -> em.createQuery(
                        "SELECT e FROM TestEvidenceEntity e WHERE e.runId = :rid ORDER BY e.createdAt ASC, e.id ASC",
                        TestEvidenceEntity.class)
                .setParameter("rid", runId)
                .getResultList());
    }
}
