package com.desktopautomation.orchestrator.workflow.api;

import com.desktopautomation.orchestrator.workflow.model.ConnectivityRequirement;
import com.desktopautomation.orchestrator.workflow.model.ExecutionMode;
import com.desktopautomation.orchestrator.workflow.model.ReversibilityClass;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import java.util.Set;

/** Client-agnostic summary DTO returned by {@code GET /api/v1/workflows}. */
public record WorkflowSummaryResponse(
        String id,
        String version,
        String name,
        String description,
        String category,
        ExecutionMode executionMode,
        ConnectivityRequirement connectivity,
        ReversibilityClass reversibility,
        Set<String> requiredCapabilities) {

    public static WorkflowSummaryResponse from(WorkflowPackage pkg) {
        return new WorkflowSummaryResponse(
                pkg.id(),
                pkg.version(),
                pkg.name(),
                pkg.description(),
                pkg.category(),
                pkg.executionMode(),
                pkg.connectivity(),
                pkg.reversibility(),
                pkg.requiredCapabilities());
    }
}
