package com.desktopautomation.orchestrator.workflow.model;

import java.util.List;
import java.util.Set;

/**
 * Pure domain representation of a declarative workflow package ({@code workflow.json}).
 * Intentionally free of Spring, UI, and LLM-vendor dependencies.
 */
public record WorkflowPackage(
        String schemaVersion,
        String id,
        String version,
        String name,
        String description,
        String category,
        ExecutionMode executionMode,
        ConnectivityRequirement connectivity,
        ReversibilityClass reversibility,
        InputSchema inputSchema,
        Set<String> requiredCapabilities,
        WorkflowInteractionConstraints interactionConstraints,
        List<WorkflowStep> steps) {

    public WorkflowPackage {
        inputSchema = inputSchema == null ? InputSchema.empty() : inputSchema;
        requiredCapabilities =
                requiredCapabilities == null ? Set.of() : Set.copyOf(requiredCapabilities);
        interactionConstraints =
                interactionConstraints == null
                        ? WorkflowInteractionConstraints.defaults()
                        : interactionConstraints;
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
