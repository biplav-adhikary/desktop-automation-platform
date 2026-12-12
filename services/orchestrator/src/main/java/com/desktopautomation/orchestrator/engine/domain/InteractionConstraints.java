package com.desktopautomation.orchestrator.engine.domain;

import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.List;
import java.util.Set;

/** Workflow-declared interaction boundaries and permitted resource scopes. */
public record InteractionConstraints(
        Set<ExecutionStrategy> allowedStrategies,
        boolean allowVisualControl,
        List<String> allowedAppBundleIds,
        List<String> allowedPaths) {

    public InteractionConstraints {
        allowedStrategies =
                allowedStrategies == null || allowedStrategies.isEmpty()
                        ? Set.of(
                                ExecutionStrategy.HEADLESS,
                                ExecutionStrategy.ACCESSIBILITY,
                                ExecutionStrategy.VISUAL,
                                ExecutionStrategy.OBSERVATION)
                        : Set.copyOf(allowedStrategies);
        allowedAppBundleIds =
                allowedAppBundleIds == null ? List.of() : List.copyOf(allowedAppBundleIds);
        allowedPaths = allowedPaths == null ? List.of() : List.copyOf(allowedPaths);
    }

    public static InteractionConstraints permissiveNonVisual() {
        return new InteractionConstraints(
                Set.of(
                        ExecutionStrategy.HEADLESS,
                        ExecutionStrategy.ACCESSIBILITY,
                        ExecutionStrategy.OBSERVATION),
                false,
                List.of(),
                List.of());
    }
}
