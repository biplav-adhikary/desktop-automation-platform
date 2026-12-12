package com.desktopautomation.orchestrator.workflow.model;

import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.List;
import java.util.Set;

/** Workflow-declared interaction strategy constraints and input-to-scope bindings. */
public record WorkflowInteractionConstraints(
        Set<ExecutionStrategy> allowedStrategies,
        boolean allowVisualControl,
        List<String> pathScopeInputFields,
        List<String> allowedAppBundleIds) {

    public WorkflowInteractionConstraints {
        allowedStrategies =
                allowedStrategies == null || allowedStrategies.isEmpty()
                        ? Set.of(
                                ExecutionStrategy.HEADLESS,
                                ExecutionStrategy.ACCESSIBILITY,
                                ExecutionStrategy.OBSERVATION)
                        : Set.copyOf(allowedStrategies);
        pathScopeInputFields =
                pathScopeInputFields == null ? List.of() : List.copyOf(pathScopeInputFields);
        allowedAppBundleIds =
                allowedAppBundleIds == null ? List.of() : List.copyOf(allowedAppBundleIds);
    }

    public static WorkflowInteractionConstraints defaults() {
        return new WorkflowInteractionConstraints(
                Set.of(
                        ExecutionStrategy.HEADLESS,
                        ExecutionStrategy.ACCESSIBILITY,
                        ExecutionStrategy.OBSERVATION),
                false,
                List.of(),
                List.of());
    }
}
