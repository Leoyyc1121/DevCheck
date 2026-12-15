package edu.devcheck.server.repository;

import edu.devcheck.contracts.DevCheckStates.AcceptanceStatus;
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
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Optional;

/**
 * Public repository and evaluation port for {@link TestRunEntity} and {@link TestEvidenceEntity}.
 */
@ApplicationScoped
public class TestRunRepository {
    public static final int MAX_TOTAL_REPORT_BYTES = 10 * 1024 * 1024;

    // Leave time for DB writes and the response within the desktop's 45 s request timeout.
    private static final int EXPLANATION_BUDGET_SECONDS = 25;
    protected Instant now() { return Instant.now(); }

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
        return submitRun(projectId,input,null);
    }

    public List<AcceptanceReportDto> submitRun(String projectId, TestRunDto input, EvidenceExplanation authorized) {
        Instant deadline = now().plusSeconds(EXPLANATION_BUDGET_SECONDS);
        if ((input.startedAt() == null) != (input.endedAt() == null)
                || (input.startedAt() != null && input.endedAt().isBefore(input.startedAt()))) {
            throw DevCheckApiException.invalidInput("Expected a valid startedAt/endedAt pair");
        }
        Set<CriterionRefDto> unique = new HashSet<>();
        for (CriterionRefDto ref : input.criteria()) {
            if (!unique.add(new CriterionRefDto(ref.acId(), ref.revision()))) {
                throw DevCheckApiException.invalidInput("Duplicate criterion revision in this run");
            }
        }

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
                var existing = replayReports(em, projectId, input);
            return new ValidatedRunContext(existing, null, null, null, null);
            }

            SourceSnapshotEntity snapshot = em.find(SourceSnapshotEntity.class, input.snapshotId());
            if (!input.snapshotId().equals(project.getLatestSnapshotId())) {
                throw DevCheckApiException.snapshotConflict("A newer source snapshot exists");
            }
            if (snapshot == null || !snapshot.getProjectId().equals(projectId)) {
                throw DevCheckApiException.snapshotConflict(
                        "Snapshot '" + input.snapshotId() + "' does not exist in project " + projectId);
            }

            List<CriterionDto> criteria = new ArrayList<>();
            List<MappingDto> mappings = new ArrayList<>();
            for (CriterionRefDto ref : input.criteria()) {
                Optional<AcceptanceCriterionEntity> crit = ProjectRepository.findCriterionExactInTx(
                        em, projectId, ref.acId(), ref.revision());
                if (crit.isEmpty() || !Integer.valueOf(ref.revision()).equals(
                        ProjectRepository.findMaxRevisionInTx(em, projectId, ref.acId()))) {
                    throw DevCheckApiException.snapshotConflict(
                            "Criterion '" + ref.acId() + "' at revision " + ref.revision() + " is not current");
                }
                criteria.add(ProjectRepository.toCriterionDto(crit.get()));

                var mapping = ProjectRepository.latestMapping(em, projectId, ref.acId(), ref.revision());
                int current = mapping.map(row -> row.getMappingVersion()).orElse(0);
                if (ref.mappingVersion() != null && ref.mappingVersion() != current) {
                    throw DevCheckApiException.snapshotConflict("Mapping changed since review");
                }
                mapping.map(ProjectRepository::toMappingDto).ifPresent(mappings::add);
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
        // The evaluator only receives deterministic inputs. Explanations run after commit.
        RunEvaluationHandler.Output evaluated;
        try {
            evaluated = handler.evaluate(new RunEvaluationHandler.Input(
                    ctx.project(),
                    ctx.snapshot(),
                    ctx.criteria(),
                    ctx.mappings(),
                    input));
        } catch (DevCheckApiException e) {
            throw e;
        } catch (Exception e) {
            throw DevCheckApiException.invalidInput(
                    "Run evaluation failed: " + HashingAndSanitizer.sanitizeText(e.getMessage()));
        }

        // Phase 3: Commit TestRun + TestEvidence + AcceptanceReport + AuditEvent atomically in one short transaction
        List<String> created = new ArrayList<>();
        List<AcceptanceReportDto> committed = tx.inNewTx(em -> {
            var currentProject = ProjectRepository.requireProject(em, projectId, LockModeType.PESSIMISTIC_WRITE);
            TestRunEntity concurrent = em.find(TestRunEntity.class, input.runId());
            if (concurrent != null) {
                if (!concurrent.getProjectId().equals(projectId)
                        || !concurrent.getRequestFingerprint().equals(fingerprint)) {
                    throw DevCheckApiException.snapshotConflict(
                            "Run ID '" + input.runId() + "' already exists with conflicting payload");
                }
                return replayReports(em, projectId, input);
            }

            // Evaluation happens outside the transaction. Recheck under the same project lock
            // used by snapshot, criterion and mapping writers. Replays above retain their history.
            if (!input.snapshotId().equals(currentProject.getLatestSnapshotId())) {
                throw DevCheckApiException.snapshotConflict("Snapshot changed during evaluation");
            }
            for (var ref : input.criteria()) {
                int reviewedVersion = ctx.mappings().stream()
                        .filter(m -> m.acId().equals(ref.acId()) && m.revision() == ref.revision())
                        .mapToInt(MappingDto::mappingVersion).findFirst().orElse(0);
                int latestVersion = ProjectRepository.latestMapping(em, projectId, ref.acId(), ref.revision())
                        .map(row -> row.getMappingVersion()).orElse(0);
                if (latestVersion != reviewedVersion || !Integer.valueOf(ref.revision()).equals(
                        ProjectRepository.findMaxRevisionInTx(em, projectId, ref.acId()))) {
                    throw DevCheckApiException.snapshotConflict("Criterion or mapping changed during evaluation");
                }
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
                    input.startedAt(),
                    input.endedAt(),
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
                int mappingVersion = ctx.mappings().stream()
                        .filter(m -> m.acId().equals(rep.acId()) && m.revision() == rep.revision())
                        .mapToInt(MappingDto::mappingVersion).findFirst().orElse(0);
                AcceptanceReportEntity reportEntity = acceptanceReportRepository.persistInCurrentTx(
                        em, projectId, runEntity, mappingVersion, input.snapshotId(), rep);
                created.add(reportEntity.getId());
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
        if (!created.isEmpty()) {
            java.util.Optional.ofNullable(authorized).or(handlerRegistry::evidenceExplanation).ifPresent(provider -> {
                for (int index = 0; index < created.size(); index++) {
                    if (!now().isBefore(deadline) || Thread.currentThread().isInterrupted()) break;
                    AcceptanceReportDto report = committed.get(index);
                    var criterion = ctx.criteria().stream().filter(c -> c.acId().equals(report.acId())
                            && c.revision() == report.revision()).findFirst();
                    if (criterion.isEmpty()) continue;
                    var facts = new EvidenceExplanation.Facts(report.acId(), report.snapshotId(), report.runId(),
                            AcceptanceStatus.valueOf(report.status()), report.reasonCodes(), report.evidenceIds(),
                            criterion.get().text(), evaluated.reports().get(index).observations());
                    committed.set(index, explainAfterCommit(created.get(index), report, facts, provider, deadline));
                }
            });
        }
        return committed;
    }

    private static List<AcceptanceReportDto> replayReports(EntityManager em, String projectId, TestRunDto input) {
        // Fingerprint equality guarantees the original order. Database timestamps can tie.
        record CriterionKey(String acId, int revision) {}
        var order = new HashMap<CriterionKey, Integer>();
        int index = 0;
        for (var ref : input.criteria()) {
            order.put(new CriterionKey(ref.acId(), ref.revision()), index++);
        }
        return em.createQuery("SELECT r FROM AcceptanceReportEntity r WHERE r.projectId = :pid AND r.runId = :rid",
                        AcceptanceReportEntity.class)
                .setParameter("pid", projectId)
                .setParameter("rid", input.runId())
                .getResultList().stream()
                .map(AcceptanceReportRepository::toAcceptanceReportDto)
                .sorted(Comparator.comparingInt(r -> order.get(new CriterionKey(r.acId(), r.revision()))))
                .toList();
    }

    private AcceptanceReportDto explainAfterCommit(String id, AcceptanceReportDto report,
                                                   EvidenceExplanation.Facts facts,
                                                   EvidenceExplanation provider, Instant deadline) {
        try {
            var explanation = provider.explain(facts, deadline);
            if (!now().isBefore(deadline)) return report;
            if (explanation == null || explanation.text() == null || explanation.text().isBlank()
                    || !facts.evidenceIds().containsAll(explanation.evidenceIds())) {
                return report;
            }
            return tx.inNewTx(em -> {
                var stored = em.find(AcceptanceReportEntity.class, id);
                stored.acceptExplanation(explanation.text());
                return AcceptanceReportRepository.toAcceptanceReportDto(stored);
            });
        } catch (RuntimeException unavailable) {
            // Provider or enrichment write failed. The original report is already durable.
            return report;
        }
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
