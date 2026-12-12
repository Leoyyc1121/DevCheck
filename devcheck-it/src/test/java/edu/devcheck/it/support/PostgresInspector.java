package edu.devcheck.it.support;

import edu.devcheck.it.env.DevCheckRuntimeHarness;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

/**
 * Direct JDBC inspection helper against PostgreSQL 16 for verifying schema migration
 * and AC-19 atomic short-transaction rollback of job results and AuditEvents.
 */
public final class PostgresInspector {
    private final DevCheckRuntimeHarness harness;

    public PostgresInspector(DevCheckRuntimeHarness harness) {
        this.harness = harness;
    }

    public Set<String> listPublicTables() throws SQLException {
        String sql = """
                SELECT table_name
                  FROM information_schema.tables
                 WHERE table_schema = 'public'
                   AND table_type = 'BASE TABLE'
                """;
        Set<String> tables = new HashSet<>();
        try (Connection conn = harness.openDbConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    public int countRows(String sql, Object... params) throws SQLException {
        try (Connection conn = harness.openDbConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public int countDraftsForJob(String jobId) throws SQLException {
        return countRows("SELECT COUNT(*) FROM test_drafts WHERE job_id = ?", jobId);
    }

    public int countChangeReportsForJob(String jobId) throws SQLException {
        return countRows("SELECT COUNT(*) FROM change_reports WHERE job_id = ?", jobId);
    }

    public int countAuditEventsForJob(String jobId) throws SQLException {
        return countRows("SELECT COUNT(*) FROM audit_events WHERE job_id = ?", jobId);
    }

    public int countPositiveCompletionAuditsForJob(String jobId) throws SQLException {
        return countRows(
                "SELECT COUNT(*) FROM audit_events WHERE job_id = ? AND action IN ('JOB_SUCCEEDED', 'DRAFT_CREATED', 'CHANGE_REPORT_CREATED')",
                jobId);
    }

    public int countJobsByIdempotencyKey(String projectId, String jobType, String idempotencyKey) throws SQLException {
        return countRows(
                "SELECT COUNT(*) FROM analysis_jobs WHERE project_id = ? AND job_type = ? AND idempotency_key = ?",
                projectId, jobType, idempotencyKey);
    }
}
