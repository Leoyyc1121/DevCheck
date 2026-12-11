package edu.devcheck.server.rest;

import edu.devcheck.server.dto.ApiDtos.ErrorDto;
import edu.devcheck.server.spi.ScriptedTestHandlers;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.DevCheckJson;
import edu.devcheck.server.support.HashingAndSanitizer;
import edu.devcheck.server.support.ServerConfig;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shared HTTP response serialization and parameter validation utilities for Jakarta REST resources.
 */
public final class RestSupport {
    public static final String HEADER_MODE = "X-DevCheck-Mode";
    public static final String HEADER_REQUEST_ID = "X-Request-Id";
    public static final String HEADER_SNAPSHOT_ID = "X-DevCheck-Snapshot-Id";

    private RestSupport() {
    }

    public static Response json(int status, Object body) {
        return Response.status(status)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .header(HEADER_MODE, ServerConfig.serverMode())
                .entity(DevCheckJson.toJson(body))
                .build();
    }

    public static Response error(int status, String code, String message, String requestId) {
        String effectiveReqId = (requestId != null && !requestId.isBlank())
                ? requestId.trim()
                : HashingAndSanitizer.newRequestId();
        String safeCode = (code != null && !code.isBlank()) ? code : "INTERNAL_ERROR";
        String safeMessage = HashingAndSanitizer.sanitizeText(message);
        return json(status, new ErrorDto(safeCode, safeMessage, effectiveReqId));
    }

    public static String requirePathParam(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            throw DevCheckApiException.invalidInput("Path parameter '" + name + "' must not be blank");
        }
        return raw;
    }

    public static String optionalQueryParam(String raw, String name) {
        if (raw == null) {
            return null;
        }
        if (raw.isBlank()) {
            throw DevCheckApiException.invalidInput("Query parameter '" + name + "' must not be blank");
        }
        return raw;
    }

    public static Integer optionalRevisionParam(String raw) {
        if (raw == null) {
            return null;
        }
        if (raw.isBlank()) {
            throw DevCheckApiException.invalidInput("Query parameter 'revision' must not be blank");
        }
        try {
            int rev = Integer.parseInt(raw.trim());
            if (rev < 0) {
                throw DevCheckApiException.invalidInput("Query parameter 'revision' must be >= 0");
            }
            return rev;
        } catch (NumberFormatException e) {
            throw DevCheckApiException.invalidInput("Query parameter 'revision' must be a valid integer");
        }
    }

    public static Map<String, String> extractJobMetadata(HttpHeaders headers) {
        if (headers == null || !ServerConfig.testHandlersEnabled()) {
            return Map.of();
        }
        Map<String, String> meta = new LinkedHashMap<>();
        copyHeaderIfPresent(headers, ScriptedTestHandlers.HEADER_DELAY_MS, meta);
        copyHeaderIfPresent(headers, ScriptedTestHandlers.HEADER_BEHAVIOR, meta);
        copyHeaderIfPresent(headers, ScriptedTestHandlers.HEADER_FAULT, meta);
        copyHeaderIfPresent(headers, ScriptedTestHandlers.HEADER_TIMEOUT_MS, meta);
        return meta;
    }

    private static void copyHeaderIfPresent(HttpHeaders headers, String name, Map<String, String> target) {
        String val = headers.getHeaderString(name);
        if (val != null && !val.isBlank()) {
            target.put(name, val.trim());
        }
    }
}
