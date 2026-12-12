package com.desktopautomation.orchestrator.engine.domain;

import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Enforces workflow capability declarations, visual control gates, and resource scope bounds. */
@Service
public class CapabilityPolicyValidator {

    public void validateInvocation(
            CapabilityDescriptor descriptor,
            Set<String> declaredWorkflowCapabilities,
            InteractionConstraints constraints,
            InvocationScope requestedScope) {
        if (declaredWorkflowCapabilities == null
                || !declaredWorkflowCapabilities.contains(descriptor.id())) {
            throw new PolicyViolationException(
                    "Capability '" + descriptor.id() + "' is not declared by the workflow.");
        }

        if (!constraints.allowedStrategies().contains(descriptor.strategy())) {
            throw new PolicyViolationException(
                    "Strategy '" + descriptor.strategy() + "' is not permitted for this workflow.");
        }

        if (descriptor.strategy() == ExecutionStrategy.VISUAL
                && descriptor.requiresControlLock()
                && !constraints.allowVisualControl()) {
            throw new PolicyViolationException(
                    "Interactive visual control is not enabled for this execution.");
        }

        InvocationScope effectiveScope =
                requestedScope == null ? InvocationScope.empty() : requestedScope;

        validateAppBundleScope(constraints.allowedAppBundleIds(), effectiveScope);
        validateFilesystemScope(descriptor, constraints.allowedPaths(), effectiveScope);
    }

    private void validateAppBundleScope(
            List<String> permittedBundles, InvocationScope requestedScope) {
        if (permittedBundles.isEmpty()) {
            return;
        }
        if (requestedScope.allowedAppBundleIds().isEmpty()) {
            throw new PolicyViolationException(
                    "Invocation scope must explicitly restrict allowedAppBundleIds within workflow"
                            + " constraints.");
        }
        for (String requestedBundle : requestedScope.allowedAppBundleIds()) {
            boolean allowed =
                    permittedBundles.stream()
                            .anyMatch(permitted -> permitted.equalsIgnoreCase(requestedBundle));
            if (!allowed) {
                throw new PolicyViolationException(
                        "Requested app bundle '"
                                + requestedBundle
                                + "' exceeds workflow allowedAppBundleIds.");
            }
        }
    }

    private void validateFilesystemScope(
            CapabilityDescriptor descriptor,
            List<String> permittedPaths,
            InvocationScope requestedScope) {
        boolean isFsCapability = descriptor.id().startsWith("native.fs.");
        if (isFsCapability && requestedScope.allowedPaths().isEmpty()) {
            throw new PolicyViolationException(
                    "Filesystem capability requires explicit allowedPaths scope.");
        }

        if (permittedPaths.isEmpty()) {
            if (isFsCapability) {
                throw new PolicyViolationException(
                        "Workflow constraints must grant allowedPaths for filesystem"
                                + " capabilities.");
            }
            return;
        }

        List<Path> normalizedRoots =
                permittedPaths.stream().map(p -> Path.of(p).toAbsolutePath().normalize()).toList();

        for (String requestedRaw : requestedScope.allowedPaths()) {
            Path requested = Path.of(requestedRaw).toAbsolutePath().normalize();
            boolean withinGrant = normalizedRoots.stream().anyMatch(requested::startsWith);
            if (!withinGrant) {
                throw new PolicyViolationException(
                        "Requested path '" + requestedRaw + "' exceeds workflow allowedPaths.");
            }
        }
    }

    public static class PolicyViolationException extends RuntimeException {
        public PolicyViolationException(String message) {
            super(message);
        }
    }
}
