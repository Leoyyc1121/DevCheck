package edu.devcheck.server.support;

import java.util.Locale;

/**
 * Centralized server configuration resolved from JVM system properties and environment variables.
 * Never permits FIXTURE mode on the production Jakarta EE server.
 */
public final class ServerConfig {
    public static final String DEFAULT_DATASOURCE_JNDI = "java:jboss/datasources/DevCheckDS";
    public static final int DEFAULT_JOB_MAX_CONCURRENCY = 2;
    public static final long DEFAULT_JOB_TIMEOUT_MS = 30_000L;
    public static final int DEFAULT_JOB_MAX_QUEUE_SIZE = 64;

    private ServerConfig() {
    }

    public static String serverMode() {
        String raw = readSetting("devcheck.mode", "DEV_CHECK_MODE", "REAL");
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("FAKE".equals(normalized)) {
            return "FAKE";
        }
        return "REAL";
    }

    public static String datasourceJndi() {
        return readSetting("devcheck.datasource.jndi", "DEV_CHECK_DS_JNDI", DEFAULT_DATASOURCE_JNDI).trim();
    }

    public static int jobMaxConcurrency() {
        int value = readInt("devcheck.jobs.maxConcurrency", "DEV_CHECK_JOB_MAX_CONCURRENCY",
                DEFAULT_JOB_MAX_CONCURRENCY);
        return Math.max(1, Math.min(value, 32));
    }

    public static long jobTimeoutMs() {
        long value = readLong("devcheck.jobs.timeoutMs", "DEV_CHECK_JOB_TIMEOUT_MS", DEFAULT_JOB_TIMEOUT_MS);
        return Math.max(50L, value);
    }

    public static int jobMaxQueueSize() {
        int value = readInt("devcheck.jobs.maxQueueSize", "DEV_CHECK_JOB_MAX_QUEUE_SIZE",
                DEFAULT_JOB_MAX_QUEUE_SIZE);
        return Math.max(1, Math.min(value, 1024));
    }

    public static boolean testHandlersEnabled() {
        String raw = readSetting("devcheck.test.handlers", "DEV_CHECK_TEST_HANDLERS", "disabled")
                .trim()
                .toLowerCase(Locale.ROOT);
        return "enabled".equals(raw) || "true".equals(raw);
    }

    /**
     * Isolates a deployment that must run WITHOUT the deterministic run-evaluation handler
     * (DEV-005). Used only to verify the 503 NOT_IMPLEMENTED guard per processor; default off.
     */
    public static boolean runHandlerDisabled() {
        String raw = readSetting("devcheck.run.disabled", "DEV_CHECK_RUN_DISABLED", "disabled")
                .trim()
                .toLowerCase(Locale.ROOT);
        return "enabled".equals(raw) || "true".equals(raw);
    }

    private static String readSetting(String sysProp, String envKey, String defaultValue) {
        String propVal = System.getProperty(sysProp);
        if (propVal != null && !propVal.isBlank()) {
            return propVal;
        }
        String envVal = System.getenv(envKey);
        if (envVal != null && !envVal.isBlank()) {
            return envVal;
        }
        return defaultValue;
    }

    private static int readInt(String sysProp, String envKey, int defaultValue) {
        String raw = readSetting(sysProp, envKey, Integer.toString(defaultValue));
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static long readLong(String sysProp, String envKey, long defaultValue) {
        String raw = readSetting(sysProp, envKey, Long.toString(defaultValue));
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
