package edu.devcheck.server.persistence;

import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Idempotent SQL schema migrator executing deploy/db/V1__init_schema.sql (packaged at /db/migration/V1__init_schema.sql).
 */
@ApplicationScoped
public class SchemaMigrator {
    private static final Logger LOG = Logger.getLogger(SchemaMigrator.class.getName());
    public static final String V1_SCRIPT_NAME = "V1__init_schema.sql";
    public static final String V1_CLASSPATH_LOCATION = "/db/migration/" + V1_SCRIPT_NAME;

    private final AtomicBoolean migrated = new AtomicBoolean(false);
    private DataSourceProvider dataSourceProvider;

    protected SchemaMigrator() {
    }

    @Inject
    public SchemaMigrator(DataSourceProvider dataSourceProvider) {
        this.dataSourceProvider = dataSourceProvider;
    }

    public synchronized boolean migrateIfNeeded() {
        if (migrated.get()) {
            return true;
        }
        try {
            DataSource ds = dataSourceProvider.resolve();
            applyMigration(ds);
            migrated.set(true);
            return true;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Database migration deferred or failed: {0}",
                    HashingAndSanitizer.sanitizeText(e.getMessage()));
            return false;
        }
    }

    public void applyMigration(DataSource dataSource) throws SQLException {
        String sqlScript = loadMigrationSql();
        String checksum = HashingAndSanitizer.sha256Hex(sqlScript);
        List<String> statements = splitSqlStatements(sqlScript);

        try (Connection conn = dataSource.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                try (Statement stmt = conn.createStatement()) {
                    for (String ddl : statements) {
                        stmt.execute(ddl);
                    }
                }
                recordMigrationVersion(conn, V1_SCRIPT_NAME, checksum);
                if (!originalAutoCommit) {
                    conn.commit();
                }
            } catch (SQLException e) {
                if (!originalAutoCommit) {
                    try {
                        conn.rollback();
                    } catch (SQLException ignored) {
                        // preserve primary SQL error
                    }
                }
                throw e;
            }
        }
    }

    public boolean checkReadiness() {
        try {
            DataSource ds = dataSourceProvider.resolve();
            if (!migrated.get()) {
                synchronized (this) {
                    if (!migrated.get()) {
                        applyMigration(ds);
                        migrated.set(true);
                    }
                }
            }
            try (Connection conn = ds.getConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT 1");
                 ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        } catch (Exception e) {
            LOG.log(Level.FINE, "Readiness DB check failed: {0}",
                    HashingAndSanitizer.sanitizeText(e.getMessage()));
            return false;
        }
    }

    public static String loadMigrationSql() {
        try (InputStream in = SchemaMigrator.class.getResourceAsStream(V1_CLASSPATH_LOCATION)) {
            if (in == null) {
                throw new IllegalStateException("Migration script not found on classpath: " + V1_CLASSPATH_LOCATION);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read migration script", e);
        }
    }

    public static List<String> splitSqlStatements(String script) {
        StringBuilder cleaned = new StringBuilder();
        for (String line : script.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                continue;
            }
            cleaned.append(line).append('\n');
        }
        List<String> statements = new ArrayList<>();
        for (String part : cleaned.toString().split(";")) {
            String stmt = part.trim();
            if (!stmt.isEmpty()) {
                statements.add(stmt);
            }
        }
        return statements;
    }

    private static void recordMigrationVersion(Connection conn, String version, String checksum) throws SQLException {
        String selectSql = "SELECT checksum FROM schema_migrations WHERE version = ?";
        try (PreparedStatement select = conn.prepareStatement(selectSql)) {
            select.setString(1, version);
            try (ResultSet rs = select.executeQuery()) {
                if (rs.next()) {
                    return;
                }
            }
        }
        String insertSql = "INSERT INTO schema_migrations (version, checksum, applied_at) VALUES (?, ?, ?)";
        try (PreparedStatement insert = conn.prepareStatement(insertSql)) {
            insert.setString(1, version);
            insert.setString(2, checksum);
            insert.setTimestamp(3, Timestamp.from(Instant.now()));
            insert.executeUpdate();
        } catch (SQLException e) {
            // Concurrent startup race on identical version PK is benign.
            if (e.getSQLState() == null || !e.getSQLState().startsWith("23")) {
                throw e;
            }
        }
    }
}
