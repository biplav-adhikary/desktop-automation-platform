package com.desktopautomation.orchestrator.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggerConfiguration;
import org.springframework.boot.logging.LoggingSystem;

class SystemLoggingServiceTest {

    @Test
    void defaultsToWarnBaselineAndSwitchesToInfoDebugWhenEnabled() {
        LoggingSystem loggingSystem = mock(LoggingSystem.class);
        when(loggingSystem.getLoggerConfiguration(SystemLoggingService.APP_LOGGER))
                .thenReturn(
                        new LoggerConfiguration(
                                SystemLoggingService.APP_LOGGER, LogLevel.WARN, LogLevel.WARN));
        when(loggingSystem.getLoggerConfiguration(LoggingSystem.ROOT_LOGGER_NAME))
                .thenReturn(
                        new LoggerConfiguration(
                                LoggingSystem.ROOT_LOGGER_NAME, LogLevel.WARN, LogLevel.WARN));

        SystemLoggingService service =
                new SystemLoggingService(loggingSystem, "/tmp/dap/orchestrator.log");

        LoggingConfigResponse initial = service.currentConfig();
        assertFalse(initial.diagnosticLoggingEnabled());
        assertEquals("WARN", initial.rootLevel());
        assertEquals("WARN", initial.appLevel());
        assertEquals("/tmp/dap/orchestrator.log", initial.logFilePath());

        when(loggingSystem.getLoggerConfiguration(SystemLoggingService.APP_LOGGER))
                .thenReturn(
                        new LoggerConfiguration(
                                SystemLoggingService.APP_LOGGER, LogLevel.DEBUG, LogLevel.DEBUG));
        when(loggingSystem.getLoggerConfiguration(LoggingSystem.ROOT_LOGGER_NAME))
                .thenReturn(
                        new LoggerConfiguration(
                                LoggingSystem.ROOT_LOGGER_NAME, LogLevel.INFO, LogLevel.INFO));

        LoggingConfigResponse enabled = service.updateDiagnosticLogging(true);
        assertTrue(enabled.diagnosticLoggingEnabled());
        assertEquals("INFO", enabled.rootLevel());
        assertEquals("DEBUG", enabled.appLevel());
        verify(loggingSystem).setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.INFO);
        verify(loggingSystem).setLogLevel(SystemLoggingService.APP_LOGGER, LogLevel.DEBUG);
        verify(loggingSystem).setLogLevel(SystemLoggingService.FLYWAY_LOGGER, LogLevel.INFO);
        verify(loggingSystem).setLogLevel(SystemLoggingService.LANGCHAIN_LOGGER, LogLevel.INFO);

        when(loggingSystem.getLoggerConfiguration(SystemLoggingService.APP_LOGGER))
                .thenReturn(
                        new LoggerConfiguration(
                                SystemLoggingService.APP_LOGGER, LogLevel.WARN, LogLevel.WARN));
        when(loggingSystem.getLoggerConfiguration(LoggingSystem.ROOT_LOGGER_NAME))
                .thenReturn(
                        new LoggerConfiguration(
                                LoggingSystem.ROOT_LOGGER_NAME, LogLevel.WARN, LogLevel.WARN));

        LoggingConfigResponse disabled = service.updateDiagnosticLogging(false);
        assertFalse(disabled.diagnosticLoggingEnabled());
        assertEquals("WARN", disabled.rootLevel());
        assertEquals("WARN", disabled.appLevel());
        verify(loggingSystem).setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.WARN);
        verify(loggingSystem).setLogLevel(SystemLoggingService.APP_LOGGER, LogLevel.WARN);
    }
}
