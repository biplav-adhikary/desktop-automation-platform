package com.desktopautomation.orchestrator.engine.api;

import java.time.Instant;

/** Metadata-only summary of a captured window/tab AX snapshot (zero raw secret text). */
public record WindowSnapshotSummary(
        String snapshotId,
        String appName,
        String bundleId,
        String windowTitle,
        int charCount,
        int redactedItemCount,
        boolean sparseTextWarning,
        boolean sensitiveWarning,
        String sensitiveReason,
        Instant capturedAt) {}
