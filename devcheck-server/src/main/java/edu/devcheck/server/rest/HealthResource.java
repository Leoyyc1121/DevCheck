package edu.devcheck.server.rest;

import edu.devcheck.server.dto.ApiDtos.HealthDto;
import edu.devcheck.server.persistence.SchemaMigrator;
import edu.devcheck.server.persistence.StartupInitializer;
import edu.devcheck.server.support.ServerConfig;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Liveness and database readiness endpoints (/api/health/live and /api/health/ready).
 * Mode is strictly REAL or FAKE (never FIXTURE).
 */
@Path("/health")
@Produces(MediaType.APPLICATION_JSON)
@RequestScoped
public class HealthResource {
    @Inject
    private SchemaMigrator schemaMigrator;

    @Inject
    private StartupInitializer startup;

    public HealthResource() {
    }

    public HealthResource(SchemaMigrator schemaMigrator) {
        this.schemaMigrator = schemaMigrator;
    }

    @GET
    @Path("/live")
    public Response live() {
        return RestSupport.json(200, new HealthDto("UP", ServerConfig.serverMode()));
    }

    @GET
    @Path("/ready")
    public Response ready() {
        String mode = ServerConfig.serverMode();
        boolean dbUp = (startup == null || startup.initializeStorage()) && schemaMigrator.checkReadiness();
        if (dbUp) {
            return RestSupport.json(200, new HealthDto("UP", mode));
        }
        return RestSupport.json(503, new HealthDto("DOWN", mode));
    }
}
