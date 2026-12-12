package edu.devcheck.it.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Deterministic OpenAPI 3.0.3 response validator backed directly by /openapi.json
 * from devcheck-contracts. Verifies status codes, required fields, additionalProperties: false,
 * types, enums, string lengths/patterns, and array constraints on real HTTP responses.
 */
public final class OpenApiContractValidator {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final JsonNode root;

    public OpenApiContractValidator() {
        try (InputStream in = Objects.requireNonNull(
                OpenApiContractValidator.class.getResourceAsStream("/openapi.json"),
                "Missing /openapi.json on classpath")) {
            this.root = JSON.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to parse /openapi.json", e);
        }
    }

    public JsonNode validateResponse(String method, String pathTemplate, int statusCode, String rawBody) {
        JsonNode pathNode = root.path("paths").path(pathTemplate);
        assertFalse(pathNode.isMissingNode(), () -> "Undeclared OpenAPI path template: " + pathTemplate);
        JsonNode opNode = pathNode.path(method.toLowerCase(Locale.ROOT));
        assertFalse(opNode.isMissingNode(), () -> "Undeclared OpenAPI operation: " + method + " " + pathTemplate);

        JsonNode responseNode = opNode.path("responses").path(Integer.toString(statusCode));
        assertFalse(responseNode.isMissingNode(),
                () -> "HTTP status " + statusCode + " is not declared in OpenAPI for "
                        + method + " " + pathTemplate + "; body=" + rawBody);

        JsonNode schemaNode = responseNode.path("content").path("application/json").path("schema");
        assertFalse(schemaNode.isMissingNode(),
                () -> "Missing application/json schema for " + method + " " + pathTemplate + " -> " + statusCode);

        assertNotNull(rawBody, "Response body must not be null");
        JsonNode bodyNode;
        try {
            bodyNode = JSON.readTree(rawBody);
        } catch (IOException e) {
            fail("Invalid JSON response for " + method + " " + pathTemplate + " (" + statusCode + "): "
                    + e.getMessage() + " | body=" + rawBody);
            return null;
        }
        assertNotNull(bodyNode, () -> "Empty JSON body for " + method + " " + pathTemplate);
        validateNode(bodyNode, schemaNode, "$");
        return bodyNode;
    }

    public void validateSchema(JsonNode value, String schemaName) {
        JsonNode schema = root.path("components").path("schemas").path(schemaName);
        assertFalse(schema.isMissingNode(), () -> "Unknown OpenAPI schema: " + schemaName);
        validateNode(value, schema, "$(" + schemaName + ")");
    }

    private void validateNode(JsonNode value, JsonNode schema, String jsonPath) {
        JsonNode resolved = resolveRef(schema);
        String type = resolved.path("type").asText("");
        switch (type) {
            case "object" -> validateObject(value, resolved, jsonPath);
            case "array" -> validateArray(value, resolved, jsonPath);
            case "string" -> validateString(value, resolved, jsonPath);
            case "integer" -> validateInteger(value, resolved, jsonPath);
            case "boolean" -> assertTrue(value.isBoolean(),
                    () -> jsonPath + ": expected boolean, got " + value.getNodeType());
            default -> fail("Unsupported schema type '" + type + "' at " + jsonPath);
        }
    }

    private void validateObject(JsonNode value, JsonNode schema, String jsonPath) {
        assertTrue(value.isObject(), () -> jsonPath + ": expected JSON object, got " + value);

        JsonNode required = schema.path("required");
        if (required.isArray()) {
            for (JsonNode reqField : required) {
                String name = reqField.asText();
                assertTrue(value.has(name) && !value.get(name).isNull(),
                        () -> jsonPath + ": missing required property '" + name + "' in " + value);
            }
        }

        JsonNode properties = schema.path("properties");
        Set<String> allowed = new HashSet<>();
        if (properties.isObject()) {
            properties.fieldNames().forEachRemaining(allowed::add);
        }

        boolean additionalAllowed = schema.path("additionalProperties").asBoolean(true);
        Iterator<String> fieldNames = value.fieldNames();
        while (fieldNames.hasNext()) {
            String field = fieldNames.next();
            if (!allowed.contains(field)) {
                if (!additionalAllowed) {
                    fail(jsonPath + ": unexpected additional property '" + field + "' in " + value);
                }
                continue;
            }
            JsonNode fieldValue = value.get(field);
            if (fieldValue != null && !fieldValue.isNull()) {
                validateNode(fieldValue, properties.get(field), jsonPath + "." + field);
            }
        }
    }

    private void validateArray(JsonNode value, JsonNode schema, String jsonPath) {
        assertTrue(value.isArray(), () -> jsonPath + ": expected JSON array, got " + value);
        if (schema.has("maxItems")) {
            int maxItems = schema.get("maxItems").asInt();
            assertTrue(value.size() <= maxItems,
                    () -> jsonPath + ": array size " + value.size() + " exceeds maxItems " + maxItems);
        }
        JsonNode itemSchema = schema.path("items");
        if (!itemSchema.isMissingNode()) {
            for (int i = 0; i < value.size(); i++) {
                validateNode(value.get(i), itemSchema, jsonPath + "[" + i + "]");
            }
        }
    }

    private void validateString(JsonNode value, JsonNode schema, String jsonPath) {
        assertTrue(value.isTextual(), () -> jsonPath + ": expected string, got " + value);
        String text = value.asText();
        if (schema.has("minLength")) {
            int min = schema.get("minLength").asInt();
            assertTrue(text.codePointCount(0, text.length()) >= min,
                    () -> jsonPath + ": string length " + text.codePointCount(0, text.length()) + " < minLength " + min);
        }
        if (schema.has("maxLength")) {
            int max = schema.get("maxLength").asInt();
            assertTrue(text.codePointCount(0, text.length()) <= max,
                    () -> jsonPath + ": string length " + text.codePointCount(0, text.length()) + " > maxLength " + max);
        }
        if (schema.has("pattern")) {
            String regex = schema.get("pattern").asText();
            assertTrue(Pattern.matches(regex, text),
                    () -> jsonPath + ": value '" + text + "' does not match pattern " + regex);
        }
        if (schema.has("enum")) {
            Set<String> allowed = new HashSet<>();
            for (JsonNode item : schema.get("enum")) {
                allowed.add(item.asText());
            }
            assertTrue(allowed.contains(text),
                    () -> jsonPath + ": value '" + text + "' not in enum " + allowed);
        }
        if ("date-time".equals(schema.path("format").asText())) {
            try {
                OffsetDateTime.parse(text);
            } catch (DateTimeParseException e) {
                fail(jsonPath + ": invalid ISO-8601 date-time '" + text + "'");
            }
        }
    }

    private void validateInteger(JsonNode value, JsonNode schema, String jsonPath) {
        assertTrue(value.isIntegralNumber(), () -> jsonPath + ": expected integer, got " + value);
        long num = value.asLong();
        if (schema.has("minimum")) {
            long min = schema.get("minimum").asLong();
            assertTrue(num >= min, () -> jsonPath + ": integer " + num + " < minimum " + min);
        }
    }

    private JsonNode resolveRef(JsonNode schema) {
        if (!schema.has("$ref")) {
            return schema;
        }
        String ref = schema.get("$ref").asText();
        assertTrue(ref.startsWith("#/"), () -> "Unsupported external $ref: " + ref);
        JsonNode current = root;
        for (String part : ref.substring(2).split("/")) {
            current = current.path(part);
            assertFalse(current.isMissingNode(), () -> "Unresolved $ref '" + ref + "' at segment '" + part + "'");
        }
        return current;
    }
}
