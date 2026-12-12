package edu.devcheck.server.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Deterministic SHA-256 hashing, ID generation, and secret/credential redaction utilities.
 */
public final class HashingAndSanitizer {
    private static final Pattern AUTH_HEADER_PATTERN = Pattern.compile(
            "(?i)(authorization)\\s*[:=]\\s*(?:(?:bearer|basic|token|apikey)\\s+)?([^\\s,;\"']+)");
    private static final Pattern BEARER_PATTERN = Pattern.compile(
            "(?i)\\b(bearer)\\s+([^\\s,;\"']+)");
    private static final Pattern SECRET_KV_PATTERN = Pattern.compile(
            "(?i)(api[_-]?key|password|passwd|secret|token)\\s*[:=]\\s*([^\\s,;\"'&]+)");

    private HashingAndSanitizer() {
    }

    public static String sha256Hex(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public static String newId(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    public static String newRequestId() {
        return "req-" + UUID.randomUUID();
    }

    public static String sanitizeText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        String sanitized = AUTH_HEADER_PATTERN.matcher(raw).replaceAll("$1=[REDACTED]");
        sanitized = BEARER_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        sanitized = SECRET_KV_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        if (sanitized.length() > 1024) {
            sanitized = sanitized.substring(0, 1024) + "...[truncated]";
        }
        return sanitized;
    }
}
