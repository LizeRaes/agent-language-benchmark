package io.github.lizeraes.alb.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;

@Configuration
public class DataSourceConfig {

    @Bean
    @Primary
    DataSource dataSource(AlbProperties properties) throws IOException {
        Files.createDirectories(properties.getDataDir());
        Files.createDirectories(properties.backupsDir());
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + properties.databaseFile().toAbsolutePath()
                + "?journal_mode=WAL&busy_timeout=5000&synchronous=NORMAL&foreign_keys=on");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(1);
        config.setPoolName("alb-sqlite");
        config.setConnectionInitSql("PRAGMA foreign_keys = ON");
        return new HikariDataSource(config);
    }
}
