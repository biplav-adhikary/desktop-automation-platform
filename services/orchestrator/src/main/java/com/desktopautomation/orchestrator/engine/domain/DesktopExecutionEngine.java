package com.desktopautomation.orchestrator.engine.domain;

import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityError;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityErrorCode;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeRequest;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeCapabilityClient;
import com.desktopautomation.orchestrator.platform.nativeclient.ResponseStatus;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;

/**
 * Coordinates policy validation, exclusive desktop control lock acquisition/release, bounded
 * retries for safe transient failures, post-action verification, and execution events.
 */
@Service
public class DesktopExecutionEngine {

    private static final int MAX_SAFE_ATTEMPTS = 2;

    private final NativeCapabilityClient nativeClient;
    private final CapabilityPolicyValidator policyValidator;
    private final ActionVerifier actionVerifier;
    private final ExecutionEventHub eventHub;

    public DesktopExecutionEngine(
            NativeCapabilityClient nativeClient,
            CapabilityPolicyValidator policyValidator,
            ActionVerifier actionVerifier,
            ExecutionEventHub eventHub) {
        this.nativeClient = nativeClient;
        this.policyValidator = policyValidator;
        this.actionVerifier = actionVerifier;
        this.eventHub = eventHub;
    }

    public CapabilityInvokeResponse executeStep(
            String executionId,
            CapabilityDescriptor descriptor,
            Set<String> declaredWorkflowCapabilities,
            InteractionConstraints constraints,
            InvocationScope scope,
            Map<String, Object> arguments,
            String lockReason,
            Predicate<Map<String, Object>> verificationPredicate) {
        policyValidator.validateInvocation(
                descriptor, declaredWorkflowCapabilities, constraints, scope);

        String leaseId = null;
        if (descriptor.requiresControlLock()) {
            CapabilityInvokeResponse lockResp =
                    nativeClient.invoke(
                            new CapabilityInvokeRequest(
                                    newRequestId(),
                                    executionId,
                                    "native.control_lock.acquire@1",
                                    null,
                                    5000L,
                                    InvocationScope.empty(),
                                    Map.of(
                                            "reason",
                                            lockReason == null || lockReason.isBlank()
                                                    ? "Interactive desktop step"
                                                    : lockReason)));
            Object rawLease = lockResp.result() == null ? null : lockResp.result().get("leaseId");
            String acquiredLease = rawLease == null ? null : rawLease.toString().trim();

            if (!lockResp.isSuccess() || acquiredLease == null || acquiredLease.isEmpty()) {
                eventHub.emit(
                        executionId,
                        "CONTROL_LOCK_FAILED",
                        "Could not acquire exclusive desktop control lock.",
                        Map.of("capabilityId", descriptor.id()));
                return lockResp.isSuccess()
                        ? new CapabilityInvokeResponse(
                                lockResp.requestId(),
                                ResponseStatus.ERROR,
                                descriptor.strategy(),
                                lockResp.durationMs(),
                                false,
                                null,
                                null,
                                new CapabilityError(
                                        CapabilityErrorCode.CONTROL_LOCK_REQUIRED,
                                        "Control lock acquisition did not return a valid leaseId.",
                                        false,
                                        null))
                        : lockResp;
            }

            leaseId = acquiredLease;
            eventHub.emit(
                    executionId,
                    "CONTROL_LOCK_ACQUIRED",
                    "Exclusive desktop control acquired for interactive step.",
                    Map.of("capabilityId", descriptor.id()));
        }

        try {
            return invokeWithBoundedRetry(
                    executionId, descriptor, leaseId, scope, arguments, verificationPredicate);
        } finally {
            if (leaseId != null) {
                nativeClient.invoke(
                        new CapabilityInvokeRequest(
                                newRequestId(),
                                executionId,
                                "native.control_lock.release@1",
                                leaseId,
                                3000L,
                                InvocationScope.empty(),
                                Map.of()));
                eventHub.emit(
                        executionId,
                        "CONTROL_LOCK_RELEASED",
                        "Exclusive desktop control released.",
                        Map.of("capabilityId", descriptor.id()));
            }
        }
    }

    private CapabilityInvokeResponse invokeWithBoundedRetry(
            String executionId,
            CapabilityDescriptor descriptor,
            String leaseId,
            InvocationScope scope,
            Map<String, Object> arguments,
            Predicate<Map<String, Object>> verificationPredicate) {
        int maxAttempts = descriptor.effectClass() == EffectClass.READ ? MAX_SAFE_ATTEMPTS : 1;
        CapabilityInvokeResponse lastResponse = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            eventHub.emit(
                    executionId,
                    attempt == 1 ? "STEP_STARTED" : "STEP_RETRYING",
                    (attempt == 1 ? "Executing " : "Retrying ")
                            + descriptor.id()
                            + " ("
                            + descriptor.strategy()
                            + ").",
                    Map.of(
                            "capabilityId",
                            descriptor.id(),
                            "strategy",
                            descriptor.strategy().name(),
                            "attempt",
                            attempt));

            lastResponse =
                    nativeClient.invoke(
                            new CapabilityInvokeRequest(
                                    newRequestId(),
                                    executionId,
                                    descriptor.id(),
                                    leaseId,
                                    10000L,
                                    scope,
                                    arguments));

            ActionVerifier.VerificationResult verification =
                    actionVerifier.verify(lastResponse, verificationPredicate);
            if (verification.verified()) {
                eventHub.emit(
                        executionId,
                        "STEP_SUCCEEDED",
                        "Completed " + descriptor.id() + ".",
                        Map.of("capabilityId", descriptor.id(), "attempt", attempt));
                return lastResponse;
            }

            boolean canRetry =
                    attempt < maxAttempts
                            && lastResponse.error() != null
                            && lastResponse.error().retryable();
            if (!canRetry) {
                eventHub.emit(
                        executionId,
                        "STEP_FAILED",
                        verification.detail(),
                        Map.of("capabilityId", descriptor.id(), "attempt", attempt));
                if (lastResponse.isSuccess()) {
                    return new CapabilityInvokeResponse(
                            lastResponse.requestId(),
                            ResponseStatus.ERROR,
                            lastResponse.strategy(),
                            lastResponse.durationMs(),
                            lastResponse.untrustedData(),
                            lastResponse.result(),
                            lastResponse.evidence(),
                            new CapabilityError(
                                    CapabilityErrorCode.INTERNAL_ERROR,
                                    verification.detail(),
                                    false,
                                    null));
                }
                return lastResponse;
            }
        }

        return lastResponse;
    }

    private static String newRequestId() {
        return "req_" + UUID.randomUUID().toString().replace("-", "");
    }
}
