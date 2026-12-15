package edu.devcheck.server;

import edu.devcheck.contracts.EvidenceExplanation;
import edu.devcheck.server.persistence.DataSourceProvider;
import edu.devcheck.server.persistence.SchemaMigrator;
import edu.devcheck.server.persistence.StartupInitializer;
import edu.devcheck.server.dto.ApiDtos.AcceptanceReportDto;
import edu.devcheck.server.dto.ApiDtos.ChangeFactDto;
import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.CriterionInputDto;
import edu.devcheck.server.dto.ApiDtos.CriterionRefDto;
import edu.devcheck.server.dto.ApiDtos.DraftJobDto;
import edu.devcheck.server.dto.ApiDtos.JobDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.ProjectInputDto;
import edu.devcheck.server.dto.ApiDtos.ReportFileDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotInputDto;
import edu.devcheck.server.dto.ApiDtos.SourceChunkDto;
import edu.devcheck.server.dto.ApiDtos.SourceFileDto;
import edu.devcheck.server.dto.ApiDtos.SuggestionDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.entity.AnalysisJobEntity;
import edu.devcheck.server.spi.ChangeJobHandler;
import edu.devcheck.server.spi.DraftJobHandler;
import edu.devcheck.server.spi.JobFaultInjector;
import edu.devcheck.server.spi.JobFaultInjector.FaultInjectedRollbackException;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.DevCheckJson;
import edu.devcheck.server.support.OpenApiSchemaValidator;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoundedJobAndAtomicRollbackTest {
    private static final String SHA_A = "a".repeat(64);
    private static final String COMMIT_SHA = "d".repeat(40);

    @Test
    void enforcesBoundedConcurrencyNonTransactionalHandlerWaitAndTimeoutIsolation() throws Exception {
        try (TestServerStack stack = TestServerStack.create("concurrency_" + UUID.randomUUID(), 2, 350L, 16)) {
            Fixture fixture = seedProjectWithCriterionAndSnapshot(stack);
            AtomicBoolean handlerSawActiveTransaction = new AtomicBoolean(false);
            CountDownLatch releaseFast = new CountDownLatch(1);
            CountDownLatch twoEntered = new CountDownLatch(2);

            stack.handlerRegistry.registerDraftHandler(req -> {
                if (stack.txRunner.isCurrentThreadInTransaction()) {
                    handlerSawActiveTransaction.set(true);
                }
                String key = req.input().jobRequest().idempotencyKey();
                if (key.startsWith("timeout")) {
                    Thread.sleep(2_000L);
                } else {
                    twoEntered.countDown();
                    releaseFast.await(2, TimeUnit.SECONDS);
                }
                return new DraftJobHandler.Candidate(
                        "src/test/java/demo/PriceTest.java",
                        "package demo; class PriceTest {}",
                        List.of("src-1"),
                        "unit-test-handler");
            });

            JobDto fast1 = stack.jobCoordinator.submitDraftJob(fixture.projectId(),
                    new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "fast-1"), Map.of());
            JobDto fast2 = stack.jobCoordinator.submitDraftJob(fixture.projectId(),
                    new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "fast-2"), Map.of());
            assertTrue(twoEntered.await(2, TimeUnit.SECONDS));

            // Third job submitted while 2 workers are busy MUST remain QUEUED until a slot frees
            JobDto queued3 = stack.jobCoordinator.submitDraftJob(fixture.projectId(),
                    new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "fast-3"), Map.of());
            assertEquals("QUEUED", stack.jobCoordinator.getJob(queued3.jobId()).status());

            // Fourth job times out while normal jobs complete
            JobDto slowTimeout = stack.jobCoordinator.submitDraftJob(fixture.projectId(),
                    new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "timeout-4"), Map.of());

            releaseFast.countDown();

            JobDto completed1 = awaitTerminalJob(stack, fast1.jobId(), Duration.ofSeconds(3));
            JobDto completed2 = awaitTerminalJob(stack, fast2.jobId(), Duration.ofSeconds(3));
            JobDto completed3 = awaitTerminalJob(stack, queued3.jobId(), Duration.ofSeconds(3));
            JobDto timedOut4 = awaitTerminalJob(stack, slowTimeout.jobId(), Duration.ofSeconds(3));

            assertFalse(handlerSawActiveTransaction.get(), "External AnalysisHandler must run outside DB transactions");
            assertTrue(stack.jobCoordinator.peakRunningCount() <= 2, "Active running jobs must respect maxConcurrency=2");

            assertEquals("SUCCEEDED", completed1.status());
            assertEquals("REVIEW_REQUIRED", completed1.draft().status());
            OpenApiSchemaValidator.validateNode(DevCheckJson.mapper().valueToTree(completed1), "Job");

            assertEquals("SUCCEEDED", completed2.status());
            assertEquals("SUCCEEDED", completed3.status());

            assertEquals("TIMEOUT", timedOut4.status());
            assertNotNull(timedOut4.error());
            assertEquals("MODEL_TIMEOUT", timedOut4.error().code());
            assertNull(timedOut4.draft());
            OpenApiSchemaValidator.validateNode(DevCheckJson.mapper().valueToTree(timedOut4), "Job");
        }
    }

    @Test
    void timedOutHandlerRetainsItsSlotUntilItActuallyExits() throws Exception {
        try (TestServerStack stack = TestServerStack.create("uncancellable_" + UUID.randomUUID(), 1, 500L, 1)) {
            Fixture fixture = seedProjectWithCriterionAndSnapshot(stack);
            CountDownLatch slowlyCancelling = new CountDownLatch(1);
            CountDownLatch releaseHandler = new CountDownLatch(1);
            CountDownLatch followupEntered = new CountDownLatch(1);

            stack.handlerRegistry.registerDraftHandler(req -> {
                if ("slow".equals(req.input().jobRequest().idempotencyKey())) {
                    try {
                        releaseHandler.await();
                    } catch (InterruptedException e) {
                        slowlyCancelling.countDown();
                        releaseHandler.await();
                    }
                } else {
                    followupEntered.countDown();
                }
                return new DraftJobHandler.Candidate(
                        "src/test/java/demo/PriceTest.java",
                        "package demo; class PriceTest {}",
                        List.of("src-1"),
                        "unit-test-handler");
            });

            try {
                JobDto slow = stack.jobCoordinator.submitDraftJob(fixture.projectId(),
                        new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "slow"), Map.of());
                assertTrue(slowlyCancelling.await(5, TimeUnit.SECONDS));
                JobDto timedOut = awaitTerminalJob(stack, slow.jobId(), Duration.ofSeconds(5));
                assertEquals("TIMEOUT", timedOut.status());
                assertNull(timedOut.draft());

                JobDto queued = stack.jobCoordinator.submitDraftJob(fixture.projectId(),
                        new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "queued"), Map.of());
                assertFalse(followupEntered.await(300, TimeUnit.MILLISECONDS));
                DevCheckApiException full = assertThrows(DevCheckApiException.class,
                        () -> stack.jobCoordinator.submitDraftJob(fixture.projectId(),
                                new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "rejected"), Map.of()));
                assertEquals("QUEUE_FULL", full.code());
                assertEquals("QUEUED", stack.jobCoordinator.getJob(queued.jobId()).status());

                releaseHandler.countDown();
                assertEquals("SUCCEEDED", awaitTerminalJob(stack, queued.jobId(), Duration.ofSeconds(5)).status());
                assertEquals("TIMEOUT", stack.jobCoordinator.getJob(slow.jobId()).status());
                assertEquals(1, stack.jobCoordinator.peakRunningCount());
                assertEquals(1, stack.testDraftRepository.findByProject(fixture.projectId()).size());
            } finally {
                releaseHandler.countDown();
            }
        }
    }

    @Test
    void lateChangeResultCannotCreateAReportOrReplaceTimeout() throws Exception {
        try (var stack = TestServerStack.create("late_change_" + UUID.randomUUID(), 1, 500L, 1)) {
            var fixture = seedProjectWithCriterionAndSnapshot(stack);
            var request = new ChangeJobDto(COMMIT_SHA, "tree-late", "idem-late",
                    List.of(new ChangeFactDto("c1", "src/A.java", "MODIFIED",
                            List.of("UNSTAGED"), null, List.of("src-1"))),
                    List.of(), List.of(new SourceChunkDto("src-1", "src/A.java", 1, "class A {}")));
            var repo = stack.analysisJobRepository;
            var id = repo.createOrGetChangeJobInShortTx(fixture.projectId(), request, true).job().jobId();
            var deadline = repo.markRunningInShortTx(id, 50L).orElseThrow();
            while (Instant.now().isBefore(deadline)) Thread.sleep(10);
            var late = new ChangeJobHandler.Candidate(request.changes(), List.of(), List.of(), null);
            for (int attempt = 0; attempt < 2; attempt++) {
                assertNull(repo.completeChangeSuccessInShortTx(id, COMMIT_SHA, "tree-late", late, null));
                assertEquals("TIMEOUT", repo.getJob(id).status());
                assertNull(repo.getJob(id).changeReport());
                assertTrue(stack.changeReportRepository.findByFilters(fixture.projectId(), null, null).isEmpty());
            }
        }
    }

    @Test
    void enforcesIdempotencySamePayloadVsConflictOnDraftChangeAndTestRuns() throws Exception {
        try (TestServerStack stack = TestServerStack.create("idempotency_" + UUID.randomUUID(), 2, 3_000L, 16)) {
            Fixture fixture = seedProjectWithCriterionAndSnapshot(stack);
            AtomicInteger draftInvocations = new AtomicInteger(0);
            AtomicInteger changeInvocations = new AtomicInteger(0);

            stack.handlerRegistry.registerDraftHandler(req -> {
                draftInvocations.incrementAndGet();
                return new DraftJobHandler.Candidate(
                        "src/test/java/demo/IdemTest.java",
                        "package demo; class IdemTest {}",
                        List.of("src-1"),
                        "test-model");
            });
            stack.handlerRegistry.registerChangeHandler(req -> {
                changeInvocations.incrementAndGet();
                return new ChangeJobHandler.Candidate(
                        req.input().jobRequest().changes(),
                        List.of(),
                        List.of(new SuggestionDto("Run mvn test", List.of("src-1"))),
                        "test-model");
            });
            stack.handlerRegistry.enableScriptedTestHandlers(); // fills scripted handlers not set above; run evaluation stays deterministic (DEV-005)

            // Draft job idempotency
            DraftJobDto draftReq = new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "idem-draft-1");
            JobDto firstDraft = stack.jobCoordinator.submitDraftJob(fixture.projectId(), draftReq, Map.of());
            JobDto duplicateDraft = stack.jobCoordinator.submitDraftJob(fixture.projectId(), draftReq, Map.of());
            assertEquals(firstDraft.jobId(), duplicateDraft.jobId());

            JobDto finishedDraft = awaitTerminalJob(stack, firstDraft.jobId(), Duration.ofSeconds(3));
            assertEquals("SUCCEEDED", finishedDraft.status());
            assertEquals(1, draftInvocations.get(), "Duplicate idempotencyKey must not invoke handler twice");
            assertEquals(1, stack.testDraftRepository.findByProject(fixture.projectId()).size());

            // Same idempotencyKey after completion also returns the single finished job
            JobDto postCompletionDup = stack.jobCoordinator.submitDraftJob(fixture.projectId(), draftReq, Map.of());
            assertEquals(firstDraft.jobId(), postCompletionDup.jobId());
            assertEquals("SUCCEEDED", postCompletionDup.status());

            // Same idempotencyKey with different payload -> 409 SNAPSHOT_CONFLICT
            SnapshotDto secondSnap = stack.projectRepository.createSnapshot(
                    fixture.projectId(),
                    new SnapshotInputDto(
                            List.of(new SourceFileDto("src/main/java/demo/Price.java", "e".repeat(64))),
                            List.of()),
                    null);
            DraftJobDto conflictingDraftReq = new DraftJobDto(secondSnap.snapshotId(), "AC-01", 1, "idem-draft-1");
            DevCheckApiException conflictEx = assertThrows(DevCheckApiException.class,
                    () -> stack.jobCoordinator.submitDraftJob(fixture.projectId(), conflictingDraftReq, Map.of()));
            assertEquals(409, conflictEx.httpStatus());
            assertEquals("SNAPSHOT_CONFLICT", conflictEx.code());

            // Change job idempotency & conflict
            ChangeJobDto changeReq = new ChangeJobDto(
                    COMMIT_SHA,
                    "tree-snap-1",
                    "idem-change-1",
                    List.of(new ChangeFactDto("c1", "src/A.java", "MODIFIED", List.of("UNSTAGED"), null, List.of("src-1"))),
                    List.of(),
                    List.of(new SourceChunkDto("src-1", "src/A.java", 1, "class A {}")));
            JobDto change1 = stack.jobCoordinator.submitChangeJob(fixture.projectId(), changeReq, Map.of());
            JobDto change2 = stack.jobCoordinator.submitChangeJob(fixture.projectId(), changeReq, Map.of());
            assertEquals(change1.jobId(), change2.jobId());
            JobDto finishedChange = awaitTerminalJob(stack, change1.jobId(), Duration.ofSeconds(3));
            assertEquals("SUCCEEDED", finishedChange.status());
            assertNotNull(finishedChange.changeReport());
            assertEquals(1, changeInvocations.get());
            assertEquals(1, stack.changeReportRepository.findByFilters(fixture.projectId(), COMMIT_SHA, null).size());

            ChangeJobDto conflictingChangeReq = new ChangeJobDto(
                    COMMIT_SHA, "tree-snap-DIFFERENT", "idem-change-1", List.of(), List.of(), List.of());
            DevCheckApiException changeConflict = assertThrows(DevCheckApiException.class,
                    () -> stack.jobCoordinator.submitChangeJob(fixture.projectId(), conflictingChangeReq, Map.of()));
            assertEquals(409, changeConflict.httpStatus());

            // TestRun idempotency & conflict (DEV-005: the deterministic evaluator is the default
            // run handler, so the uploaded report must be a real, hash-consistent Surefire document).
            stack.projectRepository.saveMapping(fixture.projectId(),
                    new MappingDto("AC-01", 1, List.of("demo.PriceTest#ok"), "reviewer-1"));
            String runXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<testsuite name=\"demo.PriceTest\" tests=\"1\">"
                    + "<testcase name=\"ok\" classname=\"demo.PriceTest\"/></testsuite>";
            String runXmlHash = edu.devcheck.contracts.ContentHashes.utf8(runXml);
            String currentSource = edu.devcheck.contracts.ContentHashes.manifest(
                Map.of("src/main/java/demo/Price.java", "e".repeat(64)));
        TestRunDto runReq = new TestRunDto(
                    "run-idem-1", secondSnap.snapshotId(), SHA_A, currentSource, currentSource, SHA_A, SHA_A,
                    true, 0, "FINISHED",
                    List.of(new CriterionRefDto("AC-01", 1)),
                    List.of(new ReportFileDto("target/surefire-reports/TEST-Price.xml", runXmlHash, runXml)));
            List<AcceptanceReportDto> reports1 = stack.testRunRepository.submitRun(fixture.projectId(), runReq);
            List<AcceptanceReportDto> reports2 = stack.testRunRepository.submitRun(fixture.projectId(), runReq);
            assertEquals(1, reports1.size());
            assertEquals("VERIFIED", reports1.get(0).status());
            assertEquals(reports1, reports2);

            TestRunDto conflictingRun = new TestRunDto(
                    "run-idem-1", secondSnap.snapshotId(), SHA_A, currentSource, currentSource, SHA_A, SHA_A,
                    true, 1, "FINISHED",
                    List.of(new CriterionRefDto("AC-01", 1)),
                    List.of(new ReportFileDto("target/surefire-reports/TEST-Price.xml", runXmlHash, runXml)));
            DevCheckApiException runConflict = assertThrows(DevCheckApiException.class,
                    () -> stack.testRunRepository.submitRun(fixture.projectId(), conflictingRun));
            assertEquals(409, runConflict.httpStatus());
        }
    }

    @Test
    void rollsBackResultAndAuditEventAtomicallyInShortTransactionOnFaultInjection() throws Exception {
        try (TestServerStack stack = TestServerStack.create("rollback_" + UUID.randomUUID(), 2, 3_000L, 16)) {
            Fixture fixture = seedProjectWithCriterionAndSnapshot(stack);

            // 1. Direct short-transaction rollback verification (both BEFORE_AUDIT and AFTER_AUDIT)
            DraftJobDto directReq = new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "direct-tx-key");
            var created = stack.analysisJobRepository.createOrGetDraftJobInShortTx(
                    fixture.projectId(), directReq, true);
            String directJobId = created.job().jobId();
            stack.analysisJobRepository.markRunningInShortTx(directJobId, 5_000L);

            DraftJobHandler.Candidate candidate1 = new DraftJobHandler.Candidate(
                    "src/test/java/demo/Rollback1Test.java",
                    "package demo; class Rollback1Test {}",
                    List.of("src-1"),
                    "test-model");

            JobFaultInjector injector = new JobFaultInjector();
            injector.armForJobId(directJobId, JobFaultInjector.Mode.FAIL_BEFORE_AUDIT);
            assertThrows(FaultInjectedRollbackException.class, () ->
                    stack.analysisJobRepository.completeDraftSuccessInShortTx(
                            directJobId, fixture.snapshotId(), "AC-01", 1, candidate1, injector));

            // Verify job stayed RUNNING, 0 TestDraft rows, 0 AuditEvent rows
            AnalysisJobEntity afterBeforeAuditRollback = stack.analysisJobRepository.findEntityById(directJobId).orElseThrow();
            assertEquals("RUNNING", afterBeforeAuditRollback.getStatus());
            assertNull(afterBeforeAuditRollback.getDraftId());
            assertEquals(0, stack.testDraftRepository.findByProject(fixture.projectId()).size());
            assertEquals(0, stack.auditEventRepository.findByJobId(directJobId).size());

            // Now test FAIL_AFTER_AUDIT (both TestDraft and AuditEvent flushed to DB, then rolled back together!)
            DraftJobHandler.Candidate candidate2 = new DraftJobHandler.Candidate(
                    "src/test/java/demo/Rollback2Test.java",
                    "package demo; class Rollback2Test {}",
                    List.of("src-1"),
                    "test-model");
            injector.armForJobId(directJobId, JobFaultInjector.Mode.FAIL_AFTER_AUDIT);
            assertThrows(FaultInjectedRollbackException.class, () ->
                    stack.analysisJobRepository.completeDraftSuccessInShortTx(
                            directJobId, fixture.snapshotId(), "AC-01", 1, candidate2, injector));

            AnalysisJobEntity afterPostAuditRollback = stack.analysisJobRepository.findEntityById(directJobId).orElseThrow();
            assertEquals("RUNNING", afterPostAuditRollback.getStatus());
            assertEquals(0, stack.testDraftRepository.findByProject(fixture.projectId()).size());
            assertEquals(0, stack.auditEventRepository.findByJobId(directJobId).size());

            // 2. End-to-end async coordinator verification with scripted test handlers enabled
            stack.handlerRegistry.enableScriptedTestHandlers();
            JobDto asyncRollbackJob = stack.jobCoordinator.submitDraftJob(
                    fixture.projectId(),
                    new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "async-rollback-key"),
                    Map.of());
            JobDto terminal = awaitTerminalJob(stack, asyncRollbackJob.jobId(), Duration.ofSeconds(3));
            assertEquals("FAILED", terminal.status());
            assertNull(terminal.draft());
            assertNotNull(terminal.error());
            assertEquals("TRANSACTION_ROLLED_BACK", terminal.error().code());
            assertEquals(0, stack.testDraftRepository.findByProject(fixture.projectId()).size());
            assertEquals(0, stack.auditEventRepository.findByJobId(asyncRollbackJob.jobId()).size());
        }
    }

    @Test
    void verdictIsDurableBeforeExplanationAndRetainsTheReviewedMapping() {
        try (TestServerStack stack = TestServerStack.create("explain_" + UUID.randomUUID())) {
            Fixture fixture = seedProjectWithCriterionAndSnapshot(stack);
            String project = fixture.projectId();
            stack.handlerRegistry.enableScriptedTestHandlers();
            stack.projectRepository.saveMapping(project,
                    new MappingDto("AC-01", 1, List.of("A#test"), "tester"));
            AtomicInteger calls = new AtomicInteger();
            stack.handlerRegistry.registerEvidenceExplanation(facts -> {
                calls.incrementAndGet();
                assertFalse(stack.txRunner.isCurrentThreadInTransaction());
                assertTrue(stack.testRunRepository.findRunById(facts.runId()).isPresent());
                assertEquals(1, stack.acceptanceReportRepository.findByFilters(
                        project, facts.runId(), null, null, null).size());
                throw new IllegalStateException("Simulated unavailable provider");
            });
            TestRunDto original = reviewedRun(fixture, "r1", 1);
            var saved = stack.testRunRepository.submitRun(project, original);
            assertEquals("NEEDS_EVIDENCE", saved.getFirst().status());
            assertEquals(1, saved.getFirst().mappingVersion());
            stack.projectRepository.saveMapping(project,
                    new MappingDto("AC-01", 1, List.of("A#corrected"), "tester", 1));
            assertEquals(saved, stack.testRunRepository.submitRun(project, original));
            assertEquals(1, calls.get());
            assertEquals(409, assertThrows(DevCheckApiException.class,
                    () -> stack.testRunRepository.submitRun(project, reviewedRun(fixture, "r2", 1))).httpStatus());
            stack.handlerRegistry.registerEvidenceExplanation(facts ->
                    new EvidenceExplanation.Explanation("Unknown source", List.of("foreign")));
            var rejected = stack.testRunRepository.submitRun(project, reviewedRun(fixture, "r3", 2));
            assertFalse(rejected.getFirst().explanation().contains("Unknown source"));
            stack.handlerRegistry.registerEvidenceExplanation(facts ->
                    new EvidenceExplanation.Explanation("No report supplied", List.of()));
            var enriched = stack.testRunRepository.submitRun(project, reviewedRun(fixture, "r4", 2));
            assertEquals(rejected.getFirst().explanation() + "\n模型说明 · No report supplied",
                    enriched.getFirst().explanation());
            assertEquals(enriched, stack.testRunRepository.submitRun(project, reviewedRun(fixture, "r4", 2)));
        }
    }

    @Test
    void tenCriteriaShareOneExplanationBudgetAndReplayKeepsCommittedResults() {
        try (var stack = TestServerStack.create("budget_" + UUID.randomUUID())) {
            var fixture = seedProjectWithCriterionAndSnapshot(stack);
            String project = fixture.projectId();
            var refs = new java.util.ArrayList<CriterionRefDto>();
            refs.add(new CriterionRefDto("AC-01", 1));
            for (int n=2; n<=10; n++) {
                String ac = "AC-" + n;
                stack.projectRepository.saveCriterion(project, new CriterionInputDto(
                        ac, "Check price", 0, List.of("src/main/java/demo/Price.java")));
                refs.add(new CriterionRefDto(ac, 1));
            }
            stack.handlerRegistry.enableScriptedTestHandlers();
            var run = new TestRunDto("run-budget", fixture.snapshotId(), SHA_A, SOURCE_HASH, SOURCE_HASH, SHA_A, SHA_A,
                    true, 0, "FINISHED", refs, List.of());
            var start = Instant.now();
            var calls = new AtomicInteger();
            var repo = new edu.devcheck.server.repository.TestRunRepository(stack.txRunner,
                    stack.acceptanceReportRepository, stack.auditEventRepository, stack.handlerRegistry) {
                @Override protected Instant now() { return start.plusSeconds(5L * calls.get()); }
            };
            EvidenceExplanation provider = facts -> {
                assertFalse(stack.txRunner.isCurrentThreadInTransaction());
                calls.incrementAndGet();
                return new EvidenceExplanation.Explanation("Enriched", facts.evidenceIds());
            };
            var reports = repo.submitRun(project, run, provider);
            assertEquals(10, reports.size());
            assertEquals(5, calls.get());
            assertEquals(4, reports.stream().filter(r -> r.explanation().endsWith("\n模型说明 · Enriched")).count());
            assertTrue(reports.stream().allMatch(r -> r.status().equals("NEEDS_EVIDENCE") && !r.explanation().isBlank()));
            assertEquals(10, repo.submitRun(project, run, provider).size());
            assertEquals(5, calls.get());
        }
    }

    private static TestRunDto reviewedRun(Fixture fixture, String runId, int version) {
        return new TestRunDto(runId, fixture.snapshotId(), SHA_A, SOURCE_HASH, SOURCE_HASH, SHA_A, SHA_A, true, 0,
                "FINISHED", List.of(new CriterionRefDto("AC-01", 1, version)), List.of());
    }

    @Test
    void delayedStorageRecoveryRunsOnlyOnce() {
        try (TestServerStack stack = TestServerStack.create("retry_" + UUID.randomUUID())) {
            Fixture fixture = seedProjectWithCriterionAndSnapshot(stack);
            var jobs = stack.analysisJobRepository;
            var interrupted = jobs.createOrGetDraftJobInShortTx(fixture.projectId(),
                    new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "old"), true).job();
            jobs.markRunningInShortTx(interrupted.jobId(), 3000);
            DataSourceProvider db = new DataSourceProvider();
            var startup = new StartupInitializer(new SchemaMigrator(db), jobs, stack.jobCoordinator);
            assertFalse(startup.initializeStorage());
            db.setOverrideDataSource(stack.dataSource);
            assertTrue(startup.initializeStorage());
            assertEquals("SERVER_RESTARTED", jobs.getJob(interrupted.jobId()).error().code());
            var fresh = jobs.createOrGetDraftJobInShortTx(fixture.projectId(),
                    new DraftJobDto(fixture.snapshotId(), "AC-01", 1, "fresh"), true).job();
            assertTrue(startup.initializeStorage());
            assertEquals("QUEUED", jobs.getJob(fresh.jobId()).status());
        }
    }

    private static final String SOURCE_HASH = edu.devcheck.contracts.ContentHashes.manifest(
            Map.of("src/main/java/demo/Price.java", SHA_A));

    private record Fixture(String projectId, String snapshotId) {
    }

    private static Fixture seedProjectWithCriterionAndSnapshot(TestServerStack stack) {
        ProjectDto project = stack.projectRepository.createProject(new ProjectInputDto("Test Project"));
        CriterionDto crit = stack.projectRepository.saveCriterion(
                project.projectId(),
                new CriterionInputDto("AC-01", "Price must be >= 0", 0, List.of("src/main/java/demo/Price.java")));
        assertEquals(1, crit.revision());
        SnapshotDto snapshot = stack.projectRepository.createSnapshot(
                project.projectId(),
                new SnapshotInputDto(
                        List.of(new SourceFileDto("src/main/java/demo/Price.java", SHA_A)),
                        List.of(new SourceChunkDto("src-1", "src/main/java/demo/Price.java", 1, "package demo;"))),
                null);
        return new Fixture(project.projectId(), snapshot.snapshotId());
    }

    private static JobDto awaitTerminalJob(TestServerStack stack, String jobId, Duration timeout)
            throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        List<String> seenStates = new ArrayList<>();
        while (Instant.now().isBefore(deadline)) {
            JobDto job = stack.jobCoordinator.getJob(jobId);
            seenStates.add(job.status());
            if ("SUCCEEDED".equals(job.status()) || "FAILED".equals(job.status()) || "TIMEOUT".equals(job.status())) {
                return job;
            }
            Thread.sleep(20L);
        }
        throw new AssertionError("Job " + jobId + " did not reach terminal state; seen=" + seenStates);
    }
}
