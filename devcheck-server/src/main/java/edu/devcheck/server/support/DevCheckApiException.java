package edu.devcheck.server.support;

/**
 * Typed domain and HTTP contract exception mapped cleanly to OpenAPI Error JSON responses.
 */
public final class DevCheckApiException extends RuntimeException {
    private final int httpStatus;
    private final String code;

    public DevCheckApiException(int httpStatus, String code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public DevCheckApiException(int httpStatus, String code, String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }

    public static DevCheckApiException invalidInput(String message) {
        return new DevCheckApiException(400, "INVALID_INPUT", message);
    }

    public static DevCheckApiException notFound(String message) {
        return new DevCheckApiException(404, "NOT_FOUND", message);
    }

    public static DevCheckApiException snapshotConflict(String message) {
        return new DevCheckApiException(409, "SNAPSHOT_CONFLICT", message);
    }

    public static DevCheckApiException notImplemented(String message) {
        return new DevCheckApiException(503, "NOT_IMPLEMENTED", message);
    }

    public static DevCheckApiException dbUnavailable(String message) {
        return new DevCheckApiException(503, "DB_UNAVAILABLE", message);
    }
}
