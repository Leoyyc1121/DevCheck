package edu.devcheck.server.rest;

import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Shared exception-to-OpenAPI-Error translation logic used by top-level {@code @Provider} mappers.
 */
public final class ApiExceptionMappers {
    private static final Logger LOG = Logger.getLogger(ApiExceptionMappers.class.getName());

    private ApiExceptionMappers() {
    }

    public static Response mapDevCheckException(DevCheckApiException exception, HttpHeaders headers) {
        return RestSupport.error(
                exception.httpStatus(),
                exception.code(),
                exception.getMessage(),
                requestId(headers));
    }

    public static Response mapWebAppException(WebApplicationException exception, HttpHeaders headers) {
        if (exception instanceof NotFoundException) {
            return RestSupport.error(404, "NOT_FOUND", "Resource not found", requestId(headers));
        }
        int status = exception.getResponse() != null ? exception.getResponse().getStatus() : 400;
        if (status == 404) {
            return RestSupport.error(404, "NOT_FOUND", "Resource not found", requestId(headers));
        }
        if (status >= 400 && status < 500) {
            return RestSupport.error(400, "INVALID_INPUT",
                    "Invalid HTTP request: " + HashingAndSanitizer.sanitizeText(exception.getMessage()),
                    requestId(headers));
        }
        return RestSupport.error(status, "INTERNAL_ERROR", "Request processing error", requestId(headers));
    }

    public static Response mapThrowable(Throwable exception, HttpHeaders headers) {
        DevCheckApiException unwrapped = findCause(exception, DevCheckApiException.class);
        if (unwrapped != null) {
            return mapDevCheckException(unwrapped, headers);
        }

        SQLException sqlEx = findCause(exception, SQLException.class);
        if (sqlEx != null) {
            String sqlState = sqlEx.getSQLState();
            if (sqlState != null && sqlState.startsWith("23")) {
                return RestSupport.error(409, "SNAPSHOT_CONFLICT",
                        "Concurrent revision or snapshot conflict", requestId(headers));
            }
            if (sqlState != null && sqlState.startsWith("08")) {
                return RestSupport.error(503, "DB_UNAVAILABLE",
                        "Database connection unavailable", requestId(headers));
            }
        }

        String reqId = requestId(headers);
        LOG.log(Level.SEVERE, "Unhandled server error [{0}]: {1}",
                new Object[]{reqId, HashingAndSanitizer.sanitizeText(exception.getMessage())});
        return RestSupport.error(500, "INTERNAL_ERROR", "Internal server error", reqId);
    }

    private static String requestId(HttpHeaders headers) {
        if (headers != null) {
            String headerVal = headers.getHeaderString(RestSupport.HEADER_REQUEST_ID);
            if (headerVal != null && !headerVal.isBlank()) {
                return headerVal.trim();
            }
        }
        return HashingAndSanitizer.newRequestId();
    }

    private static <T extends Throwable> T findCause(Throwable root, Class<T> target) {
        Throwable cur = root;
        int depth = 0;
        while (cur != null && depth++ < 16) {
            if (target.isInstance(cur)) {
                return target.cast(cur);
            }
            cur = cur.getCause();
        }
        return null;
    }
}
