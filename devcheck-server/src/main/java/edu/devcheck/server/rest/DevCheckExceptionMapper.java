package edu.devcheck.server.rest;

import edu.devcheck.server.support.DevCheckApiException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

@Provider
public class DevCheckExceptionMapper implements ExceptionMapper<DevCheckApiException> {
    @Context
    private HttpHeaders headers;

    @Override
    public Response toResponse(DevCheckApiException exception) {
        return ApiExceptionMappers.mapDevCheckException(exception, headers);
    }
}
