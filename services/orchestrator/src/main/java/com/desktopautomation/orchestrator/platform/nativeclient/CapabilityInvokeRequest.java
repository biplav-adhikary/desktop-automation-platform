package com.desktopautomation.orchestrator.platform.nativeclient;

import java.util.Map;

/** Request envelope sent to {@code POST /native/v1/capabilities/invoke}. */
public record CapabilityInvokeRequest(
        String requestId,
        String executionId,
        String capabilityId,
        String leaseId,
        Long timeoutMs,
        InvocationScope scope,
        Map<String, Object> arguments) {

    public CapabilityInvokeRequest {
        scope = scope == null ? InvocationScope.empty() : scope;
        arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
    }
}
