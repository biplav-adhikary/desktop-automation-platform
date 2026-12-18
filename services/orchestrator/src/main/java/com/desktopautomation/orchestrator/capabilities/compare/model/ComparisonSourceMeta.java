package com.desktopautomation.orchestrator.capabilities.compare.model;

/** Safe metadata describing an observed window, snapped tab, or attached local file. */
public record ComparisonSourceMeta(
        String sourceId,
        String sourceType,
        String appName,
        String bundleId,
        String title,
        int charCount,
        int redactedItemCount,
        boolean sparseTextWarning,
        boolean sensitiveWarning,
        String sensitiveReason) {}
