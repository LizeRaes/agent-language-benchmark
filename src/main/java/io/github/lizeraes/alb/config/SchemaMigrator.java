package io.github.lizeraes.alb.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Lightweight SQL migrations so persistence stays portable across SQLite and
 * later PostgreSQL or Oracle Database. Each V{n}__*.sql file is applied once.
 */
@Component
public class SchemaMigrator {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigrator.class);

    public SchemaMigrator(DataSource dataSource) {
        try {
            migrate(dataSource);
        } catch (Exception e) {
            throw new IllegalStateException("Database migration failed", e);
        }
    }

    private void migrate(DataSource dataSource) throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources("classpath:db/migration/*.sql");
        Arrays.sort(resources, Comparator.comparingInt(SchemaMigrator::versionNumber).thenComparing(Resource::getFilename));
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS schema_migrations (
                            version TEXT PRIMARY KEY,
                            applied_at TEXT NOT NULL
                        )
                        """);
            }
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename == null) {
                    continue;
                }
                if (alreadyApplied(connection, filename)) {
                    continue;
                }
                String sql = resource.getContentAsString(StandardCharsets.UTF_8);
                executeScript(connection, sql);
                try (PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO schema_migrations(version, applied_at) VALUES (?, ?)")) {
                    insert.setString(1, filename);
                    insert.setString(2, Instant.now().toString());
                    insert.executeUpdate();
                }
                log.info("Applied database migration {}", filename);
            }
            connection.commit();
        }
    }

    private boolean alreadyApplied(Connection connection, String version) throws Exception {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM schema_migrations WHERE version = ?")) {
            ps.setString(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private void executeScript(Connection connection, String sql) throws Exception {
        for (String statementSql : splitStatements(sql)) {
            if (statementSql.isBlank()) {
                continue;
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(statementSql);
            }
        }
    }

    static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : sql.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--")) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                statements.add(current.toString().trim());
                current.setLength(0);
            }
        }
        if (!current.toString().isBlank()) {
            statements.add(current.toString().trim());
        }
        return statements;
    }

    static int versionNumber(Resource resource) {
        String filename = resource.getFilename();
        if (filename == null || filename.length() < 2 || filename.charAt(0) != 'V') {
            return Integer.MAX_VALUE;
        }
        int i = 1;
        while (i < filename.length() && Character.isDigit(filename.charAt(i))) {
            i++;
        }
        if (i == 1) {
            return Integer.MAX_VALUE;
        }
        return Integer.parseInt(filename.substring(1, i));
    }
}
