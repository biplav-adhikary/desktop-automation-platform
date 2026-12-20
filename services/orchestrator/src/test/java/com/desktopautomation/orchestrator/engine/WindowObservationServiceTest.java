package com.desktopautomation.orchestrator.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.SensitiveContentRedactor;
import com.desktopautomation.orchestrator.engine.api.CaptureWindowSnapshotRequest;
import com.desktopautomation.orchestrator.engine.api.ObservableWindowSummary;
import com.desktopautomation.orchestrator.engine.api.WindowSnapshotSummary;
import com.desktopautomation.orchestrator.engine.domain.AxContextSerializer;
import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import com.desktopautomation.orchestrator.engine.domain.WindowObservationService;
import com.desktopautomation.orchestrator.engine.domain.WindowSnapshotStore;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeRequest;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeCapabilityClient;
import com.desktopautomation.orchestrator.platform.nativeclient.ResponseStatus;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WindowObservationServiceTest {

    @Test
    void excludesOwnAppAndPasswordManagersAndFlagsSensitiveTitles() {
        NativeCapabilityClient nativeClient = mock(NativeCapabilityClient.class);
        WindowSnapshotStore store = new WindowSnapshotStore();
        WindowObservationService service =
                new WindowObservationService(
                        nativeClient,
                        new AxContextSerializer(),
                        new SensitiveContentRedactor(),
                        store);

        when(nativeClient.invoke(any()))
                .thenAnswer(inv -> {
                    CapabilityInvokeRequest req = inv.getArgument(0);
                    if ("native.window.list@1".equals(req.capabilityId())) {
                        return new CapabilityInvokeResponse(
                                req.requestId(),
                                ResponseStatus.OK,
                                ExecutionStrategy.OBSERVATION,
                                5L,
                                false,
                                Map.of(
                                        "windows",
                                        List.of(
                                                Map.of(
                                                        "windowId",
                                                        10,
                                                        "pid",
                                                        100,
                                                        "bundleId",
                                                        "com.desktopautomation.platform",
                                                        "ownerName",
                                                        "Desktop Automation Platform",
                                                        "title",
                                                        "Automate",
                                                        "isOnScreen",
                                                        true,
                                                        "isMinimized",
                                                        false),
                                                Map.of(
                                                        "windowId",
                                                        11,
                                                        "pid",
                                                        101,
                                                        "bundleId",
                                                        "com.1password.1password",
                                                        "ownerName",
                                                        "1Password",
                                                        "title",
                                                        "Vault",
                                                        "isOnScreen",
                                                        true,
                                                        "isMinimized",
                                                        false),
                                                Map.of(
                                                        "windowId",
                                                        12,
                                                        "pid",
                                                        102,
                                                        "bundleId",
                                                        "com.bitwarden.desktop",
                                                        "ownerName",
                                                        "Bitwarden",
                                                        "title",
                                                        "Vault",
                                                        "isOnScreen",
                                                        true,
                                                        "isMinimized",
                                                        false),
                                                Map.of(
                                                        "windowId",
                                                        13,
                                                        "pid",
                                                        103,
                                                        "bundleId",
                                                        "com.apple.Passwords",
                                                        "ownerName",
                                                        "Passwords",
                                                        "title",
                                                        "Passwords",
                                                        "isOnScreen",
                                                        true,
                                                        "isMinimized",
                                                        false),
                                                Map.of(
                                                        "windowId",
                                                        21,
                                                        "pid",
                                                        200,
                                                        "bundleId",
                                                        "com.apple.Safari",
                                                        "ownerName",
                                                        "Safari",
                                                        "title",
                                                        "MacBook Pro 14 — Apple",
                                                        "isOnScreen",
                                                        true,
                                                        "isMinimized",
                                                        false),
                                                Map.of(
                                                        "windowId",
                                                        22,
                                                        "pid",
                                                        201,
                                                        "bundleId",
                                                        "com.google.Chrome",
                                                        "ownerName",
                                                        "Google Chrome",
                                                        "title",
                                                        "Chase Bank Sign In",
                                                        "isOnScreen",
                                                        true,
                                                        "isMinimized",
                                                        false))),
                                null,
                                null);
                    }
                    if ("native.window.focused@1".equals(req.capabilityId())) {
                        return new CapabilityInvokeResponse(
                                req.requestId(),
                                ResponseStatus.OK,
                                ExecutionStrategy.OBSERVATION,
                                3L,
                                false,
                                Map.of(
                                        "windowId",
                                        11,
                                        "pid",
                                        101,
                                        "bundleId",
                                        "com.1password.1password",
                                        "ownerName",
                                        "1Password",
                                        "title",
                                        "Vault"),
                                null,
                                null);
                    }
                    return null;
                });

        List<ObservableWindowSummary> visible = service.listObservableWindows("default");
        assertEquals(2, visible.size());
        assertEquals("MacBook Pro 14 — Apple", visible.get(0).title());
        assertFalse(visible.get(0).sensitiveWarning());
        assertEquals("Chase Bank Sign In", visible.get(1).title());
        assertTrue(visible.get(1).sensitiveWarning());

        // Attempting to capture focused 1Password window must fail closed with PolicyViolation
        assertThrows(
                CapabilityPolicyValidator.PolicyViolationException.class,
                () ->
                        service.captureSnapshot(
                                "default", new CaptureWindowSnapshotRequest(null, true, 0)));
    }

    @Test
    void capturesScrubbedStructuredAxSnapshotAndEnforcesStoreBounds() {
        NativeCapabilityClient nativeClient = mock(NativeCapabilityClient.class);
        WindowSnapshotStore store = new WindowSnapshotStore();
        WindowObservationService service =
                new WindowObservationService(
                        nativeClient,
                        new AxContextSerializer(),
                        new SensitiveContentRedactor(),
                        store);

        when(nativeClient.invoke(any()))
                .thenAnswer(inv -> {
                    CapabilityInvokeRequest req = inv.getArgument(0);
                    if ("native.window.focused@1".equals(req.capabilityId())) {
                        return new CapabilityInvokeResponse(
                                req.requestId(),
                                ResponseStatus.OK,
                                ExecutionStrategy.OBSERVATION,
                                2L,
                                false,
                                Map.of(
                                        "windowId",
                                        31,
                                        "pid",
                                        301,
                                        "bundleId",
                                        "com.apple.Safari",
                                        "ownerName",
                                        "Safari",
                                        "title",
                                        "ThinkPad X1 Carbon Review"),
                                null,
                                null);
                    }
                    if ("native.ax.inspect@1".equals(req.capabilityId())) {
                        return new CapabilityInvokeResponse(
                                req.requestId(),
                                ResponseStatus.OK,
                                ExecutionStrategy.ACCESSIBILITY,
                                10L,
                                true,
                                Map.of(
                                        "root",
                                        Map.of(
                                                "role",
                                                "AXWindow",
                                                "title",
                                                "ThinkPad X1 Carbon Review",
                                                "children",
                                                List.of(
                                                        Map.of(
                                                                "role",
                                                                "AXHeading",
                                                                "title",
                                                                "ThinkPad X1 Carbon Gen 12 — $1,549"),
                                                        Map.of(
                                                                "role",
                                                                "AXStaticText",
                                                                "value",
                                                                "32GB RAM, 1TB SSD, 15h battery. Contact sales@lenovo.example or card 4111-1111-1111-1111."),
                                                        Map.of(
                                                                "role",
                                                                "AXSecureTextField",
                                                                "value",
                                                                "super-secret-should-skip")))),
                                null,
                                null);
                    }
                    return null;
                });

        WindowSnapshotSummary snap =
                service.captureSnapshot("default", new CaptureWindowSnapshotRequest(null, true, 0));

        assertTrue(snap.redactedItemCount() >= 2);
        assertFalse(snap.sparseTextWarning());
        var stored = store.get("default", snap.snapshotId()).orElseThrow();
        assertTrue(stored.redactedContext().contains("[HEADING] ThinkPad X1 Carbon Gen 12"));
        assertTrue(stored.redactedContext().contains("[EMAIL_REDACTED]"));
        assertTrue(stored.redactedContext().contains("[CARD_REDACTED]"));
        assertFalse(stored.redactedContext().contains("super-secret-should-skip"));

        // Evicts oldest entries beyond MAX_SNAPSHOTS
        for (int i = 0; i < WindowSnapshotStore.MAX_SNAPSHOTS + 3; i++) {
            store.save(
                    "default",
                    "Safari",
                    "com.apple.Safari",
                    "Tab " + i,
                    "Text " + i,
                    0,
                    true,
                    false,
                    null);
        }
        assertTrue(store.get("default", snap.snapshotId()).isEmpty());
    }

    @Test
    void excludesWindowsProtectedProcessesAndUiaPasswordFields() {
        assertTrue(
                com.desktopautomation.orchestrator.engine.domain.WindowObservationPolicy
                        .isSelfOrProtectedApp("consent.exe", "User Account Control"));
        assertTrue(
                com.desktopautomation.orchestrator.engine.domain.WindowObservationPolicy
                        .isSelfOrProtectedApp("1Password.exe", "1Password"));
        assertTrue(
                com.desktopautomation.orchestrator.engine.domain.WindowObservationPolicy
                        .isSelfOrProtectedApp("Bitwarden.exe", "Bitwarden"));
        assertTrue(
                com.desktopautomation.orchestrator.engine.domain.WindowObservationPolicy
                        .isSelfOrProtectedApp("keepassxc.exe", "KeePassXC"));
        assertFalse(
                com.desktopautomation.orchestrator.engine.domain.WindowObservationPolicy
                        .isSelfOrProtectedApp("msedge.exe", "Microsoft Edge"));

        AxContextSerializer serializer = new AxContextSerializer();
        AxContextSerializer.SerializedAxContext serialized =
                serializer.serialize(
                        Map.of(
                                "role",
                                "AXWindow",
                                "title",
                                "Edge",
                                "children",
                                List.of(
                                        Map.of(
                                                "role",
                                                "UIA_PasswordField",
                                                "value",
                                                "windows-secret-never-emit"),
                                        Map.of("role", "AXStaticText", "value", "Public specs"))),
                        1000);
        assertFalse(serialized.text().contains("windows-secret-never-emit"));
        assertTrue(serialized.text().contains("Public specs"));
    }
}
