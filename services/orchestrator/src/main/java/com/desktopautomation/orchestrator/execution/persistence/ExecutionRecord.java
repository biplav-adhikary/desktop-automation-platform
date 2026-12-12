package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import java.time.Instant;
import java.util.Map;

/** Persistent representation of a workflow execution row in SQLite. */
public record ExecutionRecord(
        String id,
        String profileId,
        String workflowId,
        String workflowVersion,
        ExecutionState state,
        Map<String, Object> inputs,
        InvocationScope scope,
        boolean allowVisualControl,
        String currentStepId,
        Map<String, Object> checkpoint,
        Map<String, Object> summary,
        Map<String, Object> error,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt) {}
