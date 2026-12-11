package com.desktopautomation.orchestrator.engine;

import com.desktopautomation.orchestrator.nativeclient.CapabilityDescriptor;
import java.util.List;
import java.util.Map;

/** Read-only readiness snapshot exposed to the desktop UI via {@code GET /api/v1/engine/status}. */
public record EngineStatusResponse(
        boolean nativeConnected,
        Map<String, Object> permissions,
        Map<String, Object> controlLock,
        List<CapabilityDescriptor> capabilities) {}
