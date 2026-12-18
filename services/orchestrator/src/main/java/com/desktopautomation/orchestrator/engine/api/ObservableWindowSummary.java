package com.desktopautomation.orchestrator.engine.api;

/** Metadata-only summary of a live desktop window eligible for read-only AX observation. */
public record ObservableWindowSummary(
        int windowId,
        int pid,
        String bundleId,
        String appName,
        String title,
        boolean isFocused,
        boolean isMinimized,
        boolean sensitiveWarning,
        String sensitiveReason) {}
