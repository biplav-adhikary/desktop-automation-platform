package com.desktopautomation.orchestrator.runtime;

import com.desktopautomation.orchestrator.nativeclient.InvocationScope;
import java.time.Instant;
import java.util.Map;

/** Client-agnostic response DTO for a workflow execution and its active approval gate (if any). */
public record ExecutionResponse(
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
        ExecutionApprovalRecord pendingApproval,
        Map<String, Object> summary,
        Map<String, Object> error,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt) {

    public static ExecutionResponse from(
            ExecutionRecord record, ExecutionApprovalRecord pendingApproval) {
        return new ExecutionResponse(
                record.id(),
                record.profileId(),
                record.workflowId(),
                record.workflowVersion(),
                record.state(),
                record.inputs(),
                record.scope(),
                record.allowVisualControl(),
                record.currentStepId(),
                record.checkpoint(),
                pendingApproval,
                record.summary(),
                record.error(),
                record.createdAt(),
                record.updatedAt(),
                record.completedAt());
    }
}
