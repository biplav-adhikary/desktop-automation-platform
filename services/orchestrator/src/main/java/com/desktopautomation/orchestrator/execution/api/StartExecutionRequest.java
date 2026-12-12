package com.desktopautomation.orchestrator.execution.api;

import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import java.util.Map;

/** Request payload for {@code POST /api/v1/executions}. */
public record StartExecutionRequest(
        String workflowId,
        String workflowVersion,
        Map<String, Object> inputs,
        InvocationScope grantedScope,
        boolean allowVisualControl) {

    public StartExecutionRequest {
        inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
        grantedScope = grantedScope == null ? InvocationScope.empty() : grantedScope;
    }
}
