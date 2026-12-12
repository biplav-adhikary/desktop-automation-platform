package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import java.time.Instant;
import java.util.Map;

/** Persistent ordered event row in {@code execution_events}. */
public record ExecutionEventRecord(
        long sequence,
        String profileId,
        String executionId,
        ExecutionState state,
        String type,
        String message,
        String stepId,
        Map<String, Object> payload,
        Instant createdAt) {}
