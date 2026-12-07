package io.github.lizeraes.alb.persistence;

import io.github.lizeraes.alb.config.AlbProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class DatabaseBackupService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBackupService.class);
    private static final DateTimeFormatter FILE_DAY = DateTimeFormatter.ISO_LOCAL_DATE;

    private final DataSource dataSource;
    private final AlbProperties properties;
    private volatile Path lastBackup;

    public DatabaseBackupService(DataSource dataSource, AlbProperties properties) {
        this.dataSource = dataSource;
        this.properties = properties;
    }

    @Scheduled(cron = "0 15 3,15 * * *")
    public void dailyBackup() {
        backupIfDue();
    }

    public Optional<Path> backupIfDue() {
        Path today = backupFileFor(LocalDate.now(ZoneId.systemDefault()));
        if (Files.isRegularFile(today)) {
            lastBackup = today;
            pruneOldBackups();
            return Optional.of(today);
        }
        return Optional.ofNullable(backupNow());
    }

    public Path backupNow() {
        Path db = properties.databaseFile().toAbsolutePath();
        if (!Files.isRegularFile(db)) {
            log.warn("No database file yet at {}", db);
            return null;
        }
        try {
            Files.createDirectories(properties.backupsDir());
            Path dest = backupFileFor(LocalDate.now(ZoneId.systemDefault()));
            Files.deleteIfExists(dest);
            try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                statement.executeUpdate("VACUUM INTO '" + dest.toString().replace("'", "''") + "'");
            }
            lastBackup = dest;
            log.info("Wrote daily database backup {}", dest);
            pruneOldBackups();
            return dest;
        } catch (Exception e) {
            log.error("Database backup failed", e);
            return null;
        }
    }

    public void checkpoint() {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        } catch (Exception e) {
            log.warn("WAL checkpoint failed: {}", e.getMessage());
        }
    }

    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        Path latest = lastBackup != null && Files.isRegularFile(lastBackup) ? lastBackup : newestBackup().orElse(null);
        body.put("dir", properties.backupsDir().toAbsolutePath().toString());
        body.put("retentionDays", properties.getBackupRetentionDays());
        body.put("lastPath", latest == null ? null : latest.toString());
        body.put("lastAt", latest == null ? null : fileDay(latest.getFileName().toString()));
        try {
            body.put("lastBytes", latest == null ? null : Files.size(latest));
        } catch (IOException e) {
            body.put("lastBytes", null);
        }
        return body;
    }

    private Path backupFileFor(LocalDate day) {
        return properties.backupsDir().resolve("alb-" + FILE_DAY.format(day) + ".sqlite");
    }

    private Optional<Path> newestBackup() {
        return listBackupFiles().stream().max(Comparator.comparing(path -> path.getFileName().toString()));
    }

    private void pruneOldBackups() {
        LocalDate cutoff = LocalDate.now(ZoneId.systemDefault()).minusDays(properties.getBackupRetentionDays());
        for (Path file : listBackupFiles()) {
            String day = fileDay(file.getFileName().toString());
            if (day == null) {
                continue;
            }
            try {
                if (LocalDate.parse(day, FILE_DAY).isBefore(cutoff)) {
                    Files.deleteIfExists(file);
                    log.info("Removed expired database backup {}", file);
                }
            } catch (DateTimeParseException | IOException ignored) {
                // keep files we cannot parse
            }
        }
    }

    private List<Path> listBackupFiles() {
        Path dir = properties.backupsDir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "alb-*.sqlite")) {
            stream.forEach(files::add);
        } catch (IOException e) {
            return List.of();
        }
        return files;
    }

    private String fileDay(String filename) {
        if (filename == null || !filename.startsWith("alb-") || !filename.endsWith(".sqlite")) {
            return null;
        }
        return filename.substring(4, filename.length() - 7);
    }
}
