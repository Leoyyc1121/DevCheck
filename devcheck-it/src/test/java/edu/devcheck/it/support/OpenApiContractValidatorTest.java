package edu.devcheck.it.support;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OpenApiContractValidatorTest {
    private final OpenApiContractValidator validator = new OpenApiContractValidator();

    @Test
    void acceptsValidOpenApiResponses() {
        JsonNode health = validator.validateResponse(
                "GET", "/api/health/live", 200, "{\"status\":\"UP\",\"mode\":\"REAL\"}");
        assertEquals("REAL", health.path("mode").asText());
    }

    @Test
    void rejectsExtraFieldsUndeclaredStatusAndMissingRequiredFields() {
        assertThrows(AssertionFailedError.class, () ->
                validator.validateResponse(
                        "GET", "/api/health/live", 200,
                        "{\"status\":\"UP\",\"mode\":\"REAL\",\"extra\":true}"));

        assertThrows(AssertionFailedError.class, () ->
                validator.validateResponse(
                        "GET", "/api/health/live", 500,
                        "{\"code\":\"INTERNAL\",\"message\":\"err\",\"requestId\":\"r1\"}"));

        assertThrows(AssertionFailedError.class, () ->
                validator.validateResponse(
                        "POST", "/api/projects", 201,
                        "{\"projectId\":\"p1\",\"name\":\"Demo\"}"));
    }
}
