package edu.devcheck.contracts;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/** Shared wire hashes for exact file bytes, UTF-8 text and project-relative manifests. */
public final class ContentHashes {
    private ContentHashes() {
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String utf8(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String relativePath(String path) {
        String normalized = path.replace('\\', '/');
        if (normalized.isBlank() || normalized.indexOf('\0') >= 0 || normalized.matches("^[a-zA-Z]:.*")) {
            throw new IllegalArgumentException("Expected a project-relative path");
        }
        for (String part : normalized.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("Invalid relative path segment");
            }
        }
        return normalized;
    }

    public static String manifest(Map<String, String> fileHashes) {
        Map<String, String> sorted = new TreeMap<>();
        fileHashes.forEach((path, digest) -> {
            if (!digest.matches("[a-f0-9]{64}") || sorted.put(relativePath(path), digest) != null) {
                throw new IllegalArgumentException("Invalid digest or duplicate path");
            }
        });
        StringBuilder entries = new StringBuilder();
        sorted.forEach((path, digest) -> entries.append(path).append('\0').append(digest).append('\n'));
        return utf8(entries.toString());
    }
}
