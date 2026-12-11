package com.desktopautomation.orchestrator.engine;

import com.desktopautomation.orchestrator.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.nativeclient.CapabilityInvokeRequest;
import com.desktopautomation.orchestrator.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.nativeclient.NativeCapabilityClient;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Aggregates read-only native engine diagnostics (permissions, lock state, and capabilities). */
@Service
public class EngineDiagnosticsService {

    private final NativeCapabilityClient nativeClient;

    public EngineDiagnosticsService(NativeCapabilityClient nativeClient) {
        this.nativeClient = nativeClient;
    }

    public EngineStatusResponse currentStatus() {
        if (!nativeClient.isConfigured()) {
            return new EngineStatusResponse(false, Map.of(), Map.of(), List.of());
        }

        try {
            List<CapabilityDescriptor> capabilities = nativeClient.listCapabilities();
            CapabilityInvokeResponse permsResp = invokeDiagnostic("native.permissions.status@1");
            CapabilityInvokeResponse lockResp = invokeDiagnostic("native.control_lock.status@1");

            return new EngineStatusResponse(
                    permsResp.isSuccess(),
                    permsResp.result() == null ? Map.of() : permsResp.result(),
                    lockResp.result() == null ? Map.of() : lockResp.result(),
                    capabilities);
        } catch (IllegalStateException ex) {
            return new EngineStatusResponse(false, Map.of(), Map.of(), List.of());
        }
    }

    private CapabilityInvokeResponse invokeDiagnostic(String capabilityId) {
        return nativeClient.invoke(
                new CapabilityInvokeRequest(
                        "req_" + UUID.randomUUID().toString().replace("-", ""),
                        "system-diagnostics",
                        capabilityId,
                        null,
                        3000L,
                        InvocationScope.empty(),
                        Map.of()));
    }
}
