package com.desktopautomation.orchestrator.engine.api;

/** Request payload for capturing a temporary, redacted Accessibility snapshot of a window/tab. */
public record CaptureWindowSnapshotRequest(
        Integer windowId, boolean captureFocused, Integer delayMs) {}
