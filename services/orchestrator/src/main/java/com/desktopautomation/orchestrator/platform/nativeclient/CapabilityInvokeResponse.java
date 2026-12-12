package com.desktopautomation.orchestrator.platform.nativeclient;

import java.util.Map;

/** Response envelope returned by {@code POST /native/v1/capabilities/invoke}. */
public record CapabilityInvokeResponse(
        String requestId,
        ResponseStatus status,
        ExecutionStrategy strategy,
        long durationMs,
        boolean untrustedData,
        Map<String, Object> result,
        Map<String, Object> evidence,
        CapabilityError error) {

    public boolean isSuccess() {
        return status == ResponseStatus.OK;
    }
}
