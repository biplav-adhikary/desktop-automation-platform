package com.desktopautomation.orchestrator.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class SqliteDatasourceConfigTest {

    @Test
    void resolvesOsStandardDatabasePathsAcrossMacWindowsAndLinux() {
        assertThat(
                        SqliteDatasourceConfig.resolveDefaultDatabasePath(
                                "Mac OS X", "/Users/biplav", null))
                .isEqualTo(
                        Path.of(
                                "/Users/biplav",
                                "Library",
                                "Application Support",
                                "DesktopAutomationPlatform",
                                "orchestrator.db"));

        assertThat(
                        SqliteDatasourceConfig.resolveDefaultDatabasePath(
                                "Windows 11", "C:\\Users\\biplav", "D:\\LocalData"))
                .isEqualTo(
                        Path.of("D:\\LocalData", "DesktopAutomationPlatform", "orchestrator.db"));

        assertThat(
                        SqliteDatasourceConfig.resolveDefaultDatabasePath(
                                "Windows 11", "C:\\Users\\biplav", ""))
                .isEqualTo(
                        Path.of(
                                "C:\\Users\\biplav",
                                "AppData",
                                "Local",
                                "DesktopAutomationPlatform",
                                "orchestrator.db"));

        assertThat(SqliteDatasourceConfig.resolveDefaultDatabasePath("Linux", "/home/biplav", null))
                .isEqualTo(
                        Path.of(
                                "/home/biplav",
                                ".local",
                                "share",
                                "desktop-automation-platform",
                                "orchestrator.db"));
    }
}
