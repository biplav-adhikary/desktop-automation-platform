package com.desktopautomation.orchestrator.engine.domain;

import java.time.Instant;
import java.util.Map;

/** Structured execution lifecycle event emitted by the orchestration layer. */
public record ExecutionEvent(
        long sequence,
        String executionId,
        String type,
        String message,
        Instant timestamp,
        Map<String, Object> metadata) {}
