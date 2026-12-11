package edu.devcheck.server.rest;

import edu.devcheck.server.dto.ApiDtos.JobDto;
import edu.devcheck.server.job.JobExecutionCoordinator;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Asynchronous job polling endpoint (/api/jobs/{jobId}).
 */
@Path("/jobs")
@Produces(MediaType.APPLICATION_JSON)
@RequestScoped
public class JobResource {
    @Inject
    private JobExecutionCoordinator jobCoordinator;

    public JobResource() {
    }

    public JobResource(JobExecutionCoordinator jobCoordinator) {
        this.jobCoordinator = jobCoordinator;
    }

    @GET
    @Path("/{jobId}")
    public Response getJob(@PathParam("jobId") String jobId) {
        String validJobId = RestSupport.requirePathParam(jobId, "jobId");
        JobDto job = jobCoordinator.getJob(validJobId);
        return RestSupport.json(200, job);
    }
}
