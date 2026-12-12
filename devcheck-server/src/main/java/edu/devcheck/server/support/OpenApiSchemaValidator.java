package edu.devcheck.server.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Deterministic OpenAPI 3.0.3 schema validator backed directly by /openapi.json in devcheck-contracts.
 * Enforces additionalProperties: false, exact JSON scalar types (no coercion), required fields,
 * string bounds/patterns/non-blank rules, array bounds, and enums.
 */
public final class OpenApiSchemaValidator {
    private static final JsonNode SCHEMAS = DevCheckJson.readTreeResource("/openapi.json")
            .path("components")
            .path("schemas");
    private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();

    private OpenApiSchemaValidator() {
    }

    public static <T> T parseAndValidate(String rawJson, String schemaName, Class<T> dtoType) {
        JsonNode root = DevCheckJson.readTreeStrict(rawJson);
        validateNode(root, schemaName);
        try {
            return DevCheckJson.mapper().treeToValue(root, dtoType);
        } catch (JsonProcessingException e) {
            throw DevCheckApiException.invalidInput("Request payload violates schema " + schemaName);
        }
    }

    public static void validateNode(JsonNode node, String schemaName) {
        JsonNode schema = SCHEMAS.get(schemaName);
        if (schema == null || schema.isMissingNode()) {
            throw new IllegalArgumentException("Unknown OpenAPI schema: " + schemaName);
        }
        validateAgainstSchema(node, schema, "$");
    }

    public static void validateArrayOf(JsonNode node, String itemSchemaName) {
        if (node == null || !node.isArray()) {
            throw DevCheckApiException.invalidInput("$ must be a JSON array");
        }
        JsonNode itemSchema = SCHEMAS.get(itemSchemaName);
        if (itemSchema == null || itemSchema.isMissingNode()) {
            throw new IllegalArgumentException("Unknown OpenAPI schema: " + itemSchemaName);
        }
        for (int i = 0; i < node.size(); i++) {
            validateAgainstSchema(node.get(i), itemSchema, "$[" + i + "]");
        }
    }

    private static void validateAgainstSchema(JsonNode node, JsonNode schema, String path) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            throw DevCheckApiException.invalidInput("Null or missing value at " + path);
        }
        if (schema.has("$ref")) {
            String ref = schema.get("$ref").asText();
            String prefix = "#/components/schemas/";
            if (!ref.startsWith(prefix)) {
                throw new IllegalStateException("Unsupported $ref: " + ref);
            }
            String refName = ref.substring(prefix.length());
            JsonNode target = SCHEMAS.get(refName);
            if (target == null) {
                throw new IllegalStateException("Unresolved $ref: " + ref);
            }
            validateAgainstSchema(node, target, path);
            return;
        }

        String type = schema.path("type").asText();
        switch (type) {
            case "object" -> validateObject(node, schema, path);
            case "array" -> validateArray(node, schema, path);
            case "string" -> validateString(node, schema, path);
            case "integer" -> validateInteger(node, schema, path);
            case "boolean" -> {
                if (!node.isBoolean()) {
                    throw DevCheckApiException.invalidInput("Expected boolean at " + path);
                }
            }
            default -> throw new IllegalStateException("Unsupported OpenAPI type '" + type + "' at " + path);
        }
    }

    private static void validateObject(JsonNode node, JsonNode schema, String path) {
        if (!node.isObject()) {
            throw DevCheckApiException.invalidInput("Expected JSON object at " + path);
        }
        JsonNode properties = schema.path("properties");
        JsonNode required = schema.path("required");
        if (required.isArray()) {
            for (JsonNode reqField : required) {
                String fieldName = reqField.asText();
                if (!node.has(fieldName) || node.get(fieldName).isNull()) {
                    throw DevCheckApiException.invalidInput("Missing required field '" + fieldName + "' at " + path);
                }
            }
        }

        boolean disallowAdditional = schema.has("additionalProperties")
                && schema.get("additionalProperties").isBoolean()
                && !schema.get("additionalProperties").booleanValue();
        Set<String> allowedFields = new HashSet<>();
        if (properties.isObject()) {
            properties.fieldNames().forEachRemaining(allowedFields::add);
        }

        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            String fieldName = entry.getKey();
            JsonNode fieldValue = entry.getValue();
            if (!allowedFields.contains(fieldName)) {
                if (disallowAdditional) {
                    throw DevCheckApiException.invalidInput("Unexpected property '" + fieldName + "' at " + path);
                }
                continue;
            }
            validateAgainstSchema(fieldValue, properties.get(fieldName), path + "." + fieldName);
        }
    }

    private static void validateArray(JsonNode node, JsonNode schema, String path) {
        if (!node.isArray()) {
            throw DevCheckApiException.invalidInput("Expected JSON array at " + path);
        }
        if (schema.has("maxItems")) {
            int maxItems = schema.get("maxItems").asInt();
            if (node.size() > maxItems) {
                throw DevCheckApiException.invalidInput(
                        "Array exceeds maxItems (" + maxItems + ") at " + path);
            }
        }
        if (schema.has("minItems")) {
            int minItems = schema.get("minItems").asInt();
            if (node.size() < minItems) {
                throw DevCheckApiException.invalidInput(
                        "Array has fewer than minItems (" + minItems + ") at " + path);
            }
        }
        JsonNode itemsSchema = schema.get("items");
        if (itemsSchema != null) {
            for (int i = 0; i < node.size(); i++) {
                validateAgainstSchema(node.get(i), itemsSchema, path + "[" + i + "]");
            }
        }
    }

    private static void validateString(JsonNode node, JsonNode schema, String path) {
        if (!node.isTextual()) {
            throw DevCheckApiException.invalidInput("Expected string at " + path);
        }
        String value = node.asText();
        if (schema.has("minLength")) {
            int minLen = schema.get("minLength").asInt();
            if (value.length() < minLen || (minLen > 0 && value.isBlank())) {
                throw DevCheckApiException.invalidInput(
                        "String at " + path + " must be non-blank and have length >= " + minLen);
            }
        }
        if (schema.has("maxLength")) {
            int maxLen = schema.get("maxLength").asInt();
            if (value.codePointCount(0, value.length()) > maxLen) {
                throw DevCheckApiException.invalidInput(
                        "String at " + path + " exceeds maxLength " + maxLen);
            }
        }
        if (schema.has("pattern")) {
            String regex = schema.get("pattern").asText();
            Pattern pattern = PATTERNS.computeIfAbsent(regex, Pattern::compile);
            if (!pattern.matcher(value).matches()) {
                throw DevCheckApiException.invalidInput(
                        "String at " + path + " does not match required pattern " + regex);
            }
        }
        if (schema.has("enum")) {
            boolean matched = false;
            for (JsonNode allowed : schema.get("enum")) {
                if (value.equals(allowed.asText())) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                throw DevCheckApiException.invalidInput(
                        "Invalid enum value '" + value + "' at " + path);
            }
        }
        if ("date-time".equals(schema.path("format").asText())) {
            try {
                Instant.parse(value);
            } catch (DateTimeParseException e) {
                throw DevCheckApiException.invalidInput("Invalid ISO-8601 date-time at " + path);
            }
        }
    }

    private static void validateInteger(JsonNode node, JsonNode schema, String path) {
        if (!node.isIntegralNumber() || !node.canConvertToInt()) {
            throw DevCheckApiException.invalidInput("Expected 32-bit integer at " + path);
        }
        int value = node.intValue();
        if (schema.has("minimum")) {
            int min = schema.get("minimum").asInt();
            if (value < min) {
                throw DevCheckApiException.invalidInput(
                        "Integer at " + path + " must be >= " + min);
            }
        }
        if (schema.has("maximum")) {
            int max = schema.get("maximum").asInt();
            if (value > max) {
                throw DevCheckApiException.invalidInput(
                        "Integer at " + path + " must be <= " + max);
            }
        }
    }
}
