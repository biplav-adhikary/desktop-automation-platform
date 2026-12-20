package com.desktopautomation.orchestrator.platform.persistence;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

/**
 * Configures the single-owner local SQLite {@link DataSource} with {@code WAL} mode, foreign-key
 * enforcement, and busy-timeout handling.
 */
@Configuration
public class SqliteDatasourceConfig {

    @Bean
    public DataSource dataSource(SqlitePersistenceProperties properties) {
        String configuredPath = properties.dbPath();
        String jdbcUrl = resolveJdbcUrl(configuredPath);

        SQLiteConfig sqliteConfig = new SQLiteConfig();
        sqliteConfig.enforceForeignKeys(true);
        sqliteConfig.setBusyTimeout(5000);
        if (!jdbcUrl.contains(":memory:")) {
            sqliteConfig.setJournalMode(SQLiteConfig.JournalMode.WAL);
        }

        SQLiteDataSource sqliteDataSource = new SQLiteDataSource(sqliteConfig);
        sqliteDataSource.setUrl(jdbcUrl);

        HikariConfig config = new HikariConfig();
        config.setPoolName("orchestrator-sqlite-pool");
        config.setDataSource(sqliteDataSource);
        // SQLite supports a single writer at a time; pool size 1 avoids SQLITE_BUSY contention
        // and keeps in-memory test databases alive across transactions.
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }

    static String resolveJdbcUrl(String configuredPath) {
        if (configuredPath != null && !configuredPath.isBlank()) {
            String trimmed = configuredPath.trim();
            if (trimmed.equals(":memory:") || trimmed.startsWith("jdbc:sqlite:")) {
                return trimmed.startsWith("jdbc:sqlite:") ? trimmed : "jdbc:sqlite::memory:";
            }
            Path explicit = Path.of(trimmed).toAbsolutePath().normalize();
            ensureParentDir(explicit);
            return "jdbc:sqlite:" + explicit;
        }

        Path defaultPath = defaultDatabasePath();
        ensureParentDir(defaultPath);
        return "jdbc:sqlite:" + defaultPath;
    }

    private static Path defaultDatabasePath() {
        return resolveDefaultDatabasePath(
                System.getProperty("os.name", ""),
                System.getProperty("user.home", "."),
                System.getenv("LOCALAPPDATA"));
    }

    static Path resolveDefaultDatabasePath(String osName, String userHome, String localAppData) {
        String os = osName == null ? "" : osName.toLowerCase();
        String home = (userHome == null || userHome.isBlank()) ? "." : userHome;
        if (os.contains("mac")) {
            return Path.of(
                    home,
                    "Library",
                    "Application Support",
                    "DesktopAutomationPlatform",
                    "orchestrator.db");
        }
        if (os.contains("win")) {
            if (localAppData != null && !localAppData.isBlank()) {
                return Path.of(localAppData.trim(), "DesktopAutomationPlatform", "orchestrator.db");
            }
            return Path.of(
                    home, "AppData", "Local", "DesktopAutomationPlatform", "orchestrator.db");
        }
        return Path.of(home, ".local", "share", "desktop-automation-platform", "orchestrator.db");
    }

    private static void ensureParentDir(Path dbFile) {
        Path parent = dbFile.getParent();
        if (parent != null) {
            try {
                Files.createDirectories(parent);
            } catch (IOException ex) {
                throw new IllegalStateException(
                        "Failed to create SQLite database directory: " + parent, ex);
            }
        }
    }
}
