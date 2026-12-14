package edu.devcheck.server.rest;

import edu.devcheck.server.dto.ApiDtos.AcceptanceReportDto;
import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.ChangeReportDto;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.CriterionInputDto;
import edu.devcheck.server.dto.ApiDtos.DraftJobDto;
import edu.devcheck.server.spi.ModelAccess;
import edu.devcheck.server.spi.ChangeAnalysis;
import edu.devcheck.server.dto.ApiDtos.JobDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.ProjectInputDto;
import edu.devcheck.server.dto.ApiDtos.ProjectStateDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotInputDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.job.JobExecutionCoordinator;
import edu.devcheck.server.persistence.StartupInitializer;
import edu.devcheck.server.repository.AcceptanceReportRepository;
import edu.devcheck.server.repository.TestDraftRepository;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.repository.ChangeReportRepository;
import edu.devcheck.server.repository.ProjectRepository;
import edu.devcheck.server.repository.TestRunRepository;
import edu.devcheck.server.support.OpenApiSchemaValidator;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;

/**
 * Project-scoped Jakarta REST endpoints covering projects, criteria, snapshots, mappings,
 * draft-jobs, runs, acceptance-reports, change-jobs, and change-reports.
 */
@Path("/projects")
@Produces(MediaType.APPLICATION_JSON)
@RequestScoped
public class ProjectResource {
    @Inject
    private ProjectRepository projectRepository;

    @Inject
    private AcceptanceReportRepository acceptanceReportRepository;

    @Inject
    private ChangeReportRepository changeReportRepository;

    @Inject
    private TestRunRepository testRunRepository;

    @Inject
    private JobExecutionCoordinator jobCoordinator;

    @Inject
    private StartupInitializer startup;

    @Inject
    private TestDraftRepository drafts;

    private void requireStorageInitialized() {
        if (startup != null && !startup.initializeStorage()) {
            throw DevCheckApiException.dbUnavailable("Storage initialization pending");
        }
    }

    public ProjectResource() {
    }

    public ProjectResource(ProjectRepository projectRepository,
                           AcceptanceReportRepository acceptanceReportRepository,
                           ChangeReportRepository changeReportRepository,
                           TestRunRepository testRunRepository,
                           JobExecutionCoordinator jobCoordinator) {
        this.projectRepository = projectRepository;
        this.acceptanceReportRepository = acceptanceReportRepository;
        this.changeReportRepository = changeReportRepository;
        this.testRunRepository = testRunRepository;
        this.jobCoordinator = jobCoordinator;
    }

    @GET
    public Response listProjects() {
        List<ProjectDto> projects = projectRepository.listProjects();
        return RestSupport.json(200, projects);
    }

    @POST
    public Response createProject(String rawJson) {
        ProjectInputDto input = OpenApiSchemaValidator.parseAndValidate(
                rawJson, "ProjectInput", ProjectInputDto.class);
        ProjectDto created = projectRepository.createProject(input);
        return RestSupport.json(201, created);
    }

    @GET
    @Path("/{projectId}")
    public Response getProject(@PathParam("projectId") String projectId) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        ProjectStateDto state = projectRepository.getProjectState(validProjectId);
        return RestSupport.json(200, state);
    }

    @POST
    @Path("/{projectId}/criteria")
    public Response saveCriterion(@PathParam("projectId") String projectId, String rawJson) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        CriterionInputDto input = OpenApiSchemaValidator.parseAndValidate(
                rawJson, "CriterionInput", CriterionInputDto.class);
        CriterionDto saved = projectRepository.saveCriterion(validProjectId, input);
        return RestSupport.json(201, saved);
    }

    @GET
    @Path("/{projectId}/criteria/{acId}")
    public Response getCriterion(@PathParam("projectId") String projectId,
                                 @PathParam("acId") String acId,
                                 @QueryParam("revision") String revision) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        String validAcId = RestSupport.requirePathParam(acId, "acId");
        Integer parsedRevision = RestSupport.optionalRevisionParam(revision);
        CriterionDto criterion = projectRepository.getCriterion(validProjectId, validAcId, parsedRevision);
        return RestSupport.json(200, criterion);
    }

    @POST
    @Path("/{projectId}/snapshots")
    public Response createSnapshot(@PathParam("projectId") String projectId,
                                   String rawJson,
                                   @Context HttpHeaders headers) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        SnapshotInputDto input = OpenApiSchemaValidator.parseAndValidate(
                rawJson, "SnapshotInput", SnapshotInputDto.class);
        String requestedSnapshotId = headers != null
                ? headers.getHeaderString(RestSupport.HEADER_SNAPSHOT_ID)
                : null;
        SnapshotDto created = projectRepository.createSnapshot(validProjectId, input, requestedSnapshotId);
        return RestSupport.json(201, created);
    }

    @GET
    @Path("/{projectId}/snapshots/{snapshotId}")
    public Response getSnapshot(@PathParam("projectId") String projectId,
                                @PathParam("snapshotId") String snapshotId) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        String validSnapshotId = RestSupport.requirePathParam(snapshotId, "snapshotId");
        SnapshotDto snapshot = projectRepository.getSnapshot(validProjectId, validSnapshotId);
        return RestSupport.json(200, snapshot);
    }

    @POST
    @Path("/{projectId}/mappings")
    public Response saveMapping(@PathParam("projectId") String projectId, String rawJson) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        MappingDto input = OpenApiSchemaValidator.parseAndValidate(rawJson, "Mapping", MappingDto.class);
        MappingDto saved = projectRepository.saveMapping(validProjectId, input);
        return RestSupport.json(201, saved);
    }

    @GET
    @Path("/{projectId}/mappings/history")
    public Response mappingHistory(@PathParam("projectId") String projectId,
                                   @QueryParam("acId") String acId,
                                   @QueryParam("revision") String revision) {
        Integer rev = RestSupport.optionalRevisionParam(revision);
        if (acId == null || acId.isBlank() || rev == null || rev < 1) {
            throw DevCheckApiException.invalidInput("Expected acId and a positive revision");
        }
        return RestSupport.json(200, projectRepository.mappingHistory(projectId, acId, rev));
    }

    @GET
    @Path("/{projectId}/mappings")
    public Response getMappings(@PathParam("projectId") String projectId,
                                @QueryParam("acId") String acId,
                                @QueryParam("revision") String revision) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        String validAcId = RestSupport.optionalQueryParam(acId, "acId");
        Integer parsedRevision = RestSupport.optionalRevisionParam(revision);
        List<MappingDto> mappings = projectRepository.findMappings(validProjectId, validAcId, parsedRevision);
        return RestSupport.json(200, mappings);
    }

    @GET
    @Path("/{projectId}/drafts")
    public Response listDrafts(@PathParam("projectId") String projectId) {
        return RestSupport.json(200, drafts.findByProject(RestSupport.requirePathParam(projectId, "projectId")));
    }

    @POST
    @Path("/{projectId}/draft-jobs")
    public Response submitDraftJob(@PathParam("projectId") String projectId,
                                   String rawJson,
                                   @Context HttpHeaders headers) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        DraftJobDto input = OpenApiSchemaValidator.parseAndValidate(rawJson, "DraftJob", DraftJobDto.class);
        requireStorageInitialized();
        var access = ModelAccess.resolve(headers, validProjectId+"/draft-jobs:"+rawJson);
        JobDto job = jobCoordinator.submitDraftJob(
                validProjectId, input, RestSupport.extractJobMetadata(headers),
                access==null ? null : ModelAccess.handler(access));
        return RestSupport.json(202, job);
    }

    public Response submitRun(String projectId, String rawJson) {
        return submitRun(projectId,rawJson,null);
    }

    @POST
    @Path("/{projectId}/runs")
    public Response submitRun(@PathParam("projectId") String projectId, String rawJson,
                              @Context HttpHeaders headers) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        TestRunDto input = OpenApiSchemaValidator.parseAndValidate(rawJson, "TestRun", TestRunDto.class);
        edu.devcheck.contracts.EvidenceExplanation explanation = null;
        try { explanation = ModelAccess.resolve(headers,validProjectId+"/runs:"+rawJson); }
        catch (edu.devcheck.server.support.DevCheckApiException unavailable) {
            // Optional explanations never block deterministic evaluation.
        }
        List<AcceptanceReportDto> reports = testRunRepository.submitRun(validProjectId,input,explanation);
        return RestSupport.json(201, reports);
    }

    @GET
    @Path("/{projectId}/acceptance-reports")
    public Response getAcceptanceReports(@PathParam("projectId") String projectId,
                                         @QueryParam("runId") String runId,
                                         @QueryParam("snapshotId") String snapshotId,
                                         @QueryParam("acId") String acId,
                                         @QueryParam("revision") String revision) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        String validRunId = RestSupport.optionalQueryParam(runId, "runId");
        String validSnapshotId = RestSupport.optionalQueryParam(snapshotId, "snapshotId");
        String validAcId = RestSupport.optionalQueryParam(acId, "acId");
        Integer parsedRevision = RestSupport.optionalRevisionParam(revision);
        List<AcceptanceReportDto> reports = acceptanceReportRepository.findByFilters(
                validProjectId, validRunId, validSnapshotId, validAcId, parsedRevision);
        return RestSupport.json(200, reports);
    }

    @POST
    @Path("/{projectId}/change-jobs")
    public Response submitChangeJob(@PathParam("projectId") String projectId,
                                    String rawJson,
                                    @Context HttpHeaders headers) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        ChangeJobDto input = OpenApiSchemaValidator.parseAndValidate(rawJson, "ChangeJob", ChangeJobDto.class);
        requireStorageInitialized();
        JobDto job = jobCoordinator.submitChangeJob(
                validProjectId, input, RestSupport.extractJobMetadata(headers),
                ChangeAnalysis.forRequest(headers, validProjectId + "/change-jobs:" + rawJson));
        return RestSupport.json(202, job);
    }

    @GET
    @Path("/{projectId}/change-reports")
    public Response getChangeReports(@PathParam("projectId") String projectId,
                                     @QueryParam("baselineCommitSha") String baselineCommitSha,
                                     @QueryParam("workingTreeSnapshotId") String workingTreeSnapshotId) {
        String validProjectId = RestSupport.requirePathParam(projectId, "projectId");
        String validSha = RestSupport.optionalQueryParam(baselineCommitSha, "baselineCommitSha");
        String validTreeSnap = RestSupport.optionalQueryParam(workingTreeSnapshotId, "workingTreeSnapshotId");
        List<ChangeReportDto> reports = changeReportRepository.findByFilters(
                validProjectId, validSha, validTreeSnap);
        return RestSupport.json(200, reports);
    }
}
