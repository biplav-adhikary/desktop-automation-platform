package com.desktopautomation.orchestrator.diagnostics;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggerConfiguration;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.stereotype.Service;

/**
 * Manages live orchestrator log verbosity via Spring Boot's {@link LoggingSystem} without
 * restarting the local process.
 *
 * <p>Default production mode logs {@code WARN} and {@code ERROR} only. Enabling diagnostic mode
 * elevates the root logger to {@code INFO} and {@code com.desktopautomation} to {@code DEBUG}.
 */
@Service
public class SystemLoggingService {

    static final String APP_LOGGER = "com.desktopautomation";
    static final String FLYWAY_LOGGER = "org.flywaydb";
    static final String LANGCHAIN_LOGGER = "dev.langchain4j";

    private static final Logger log = LoggerFactory.getLogger(SystemLoggingService.class);

    private final LoggingSystem loggingSystem;
    private final String logFilePath;
    private final AtomicBoolean diagnosticEnabled;

    public SystemLoggingService(
            LoggingSystem loggingSystem, @Value("${logging.file.name:}") String logFilePath) {
        this.loggingSystem = loggingSystem;
        this.logFilePath = logFilePath == null ? "" : logFilePath.trim();
        this.diagnosticEnabled = new AtomicBoolean(detectInitialDiagnosticState(loggingSystem));
    }

    public LoggingConfigResponse currentConfig() {
        boolean enabled = diagnosticEnabled.get();
        return new LoggingConfigResponse(
                enabled,
                resolveLevelName(
                        LoggingSystem.ROOT_LOGGER_NAME, enabled ? LogLevel.INFO : LogLevel.WARN),
                resolveLevelName(APP_LOGGER, enabled ? LogLevel.DEBUG : LogLevel.WARN),
                logFilePath.isEmpty() ? null : logFilePath);
    }

    public LoggingConfigResponse updateDiagnosticLogging(boolean enabled) {
        if (enabled) {
            loggingSystem.setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.INFO);
            loggingSystem.setLogLevel(APP_LOGGER, LogLevel.DEBUG);
            loggingSystem.setLogLevel(FLYWAY_LOGGER, LogLevel.INFO);
            loggingSystem.setLogLevel(LANGCHAIN_LOGGER, LogLevel.INFO);
            diagnosticEnabled.set(true);
            log.info(
                    "Diagnostic logging enabled (root=INFO, {}=DEBUG, file={})",
                    APP_LOGGER,
                    logFilePath.isEmpty() ? "console-only" : logFilePath);
        } else {
            log.info("Disabling diagnostic logging; returning to WARN/ERROR baseline.");
            loggingSystem.setLogLevel(LoggingSystem.ROOT_LOGGER_NAME, LogLevel.WARN);
            loggingSystem.setLogLevel(APP_LOGGER, LogLevel.WARN);
            loggingSystem.setLogLevel(FLYWAY_LOGGER, LogLevel.WARN);
            loggingSystem.setLogLevel(LANGCHAIN_LOGGER, LogLevel.WARN);
            diagnosticEnabled.set(false);
        }
        return currentConfig();
    }

    private boolean detectInitialDiagnosticState(LoggingSystem system) {
        LoggerConfiguration appConfig = system.getLoggerConfiguration(APP_LOGGER);
        LogLevel effective = appConfig != null ? appConfig.getEffectiveLevel() : null;
        return effective == LogLevel.DEBUG
                || effective == LogLevel.INFO
                || effective == LogLevel.TRACE;
    }

    private String resolveLevelName(String loggerName, LogLevel fallback) {
        LoggerConfiguration config = loggingSystem.getLoggerConfiguration(loggerName);
        if (config != null && config.getEffectiveLevel() != null) {
            return config.getEffectiveLevel().name();
        }
        return fallback.name();
    }
}
