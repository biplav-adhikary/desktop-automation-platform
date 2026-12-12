package com.desktopautomation.orchestrator.diagnostics;

/** Request body to toggle verbose diagnostic (INFO/DEBUG) logging at runtime. */
public record UpdateLoggingConfigRequest(boolean diagnosticLoggingEnabled) {}
