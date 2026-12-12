package com.desktopautomation.orchestrator.diagnostics;

/** Current runtime logging configuration reported by the orchestrator. */
public record LoggingConfigResponse(
        boolean diagnosticLoggingEnabled, String rootLevel, String appLevel, String logFilePath) {}
