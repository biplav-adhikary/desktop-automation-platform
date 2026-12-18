package com.desktopautomation.orchestrator.engine.domain;

import com.desktopautomation.orchestrator.engine.api.CaptureWindowSnapshotRequest;
import com.desktopautomation.orchestrator.engine.api.ObservableWindowSummary;
import com.desktopautomation.orchestrator.engine.api.WindowSnapshotSummary;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityError;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeRequest;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeCapabilityClient;
import com.desktopautomation.orchestrator.platform.security.InlineTextScrubber;
import com.desktopautomation.orchestrator.platform.web.ConflictException;
import com.desktopautomation.orchestrator.platform.web.ResourceNotFoundException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Read-only window & Accessibility observation service used to list open desktop windows and
 * capture privacy-scrubbed AX snapshots for workflows such as Compare & Decide.
 */
@Service
public class WindowObservationService {

    private static final int BROWSER_AX_MAX_DEPTH = 24;
    private static final int BROWSER_AX_MAX_NODES = 1500;
    private static final int MAX_DELAY_MS = 15000;

    private final NativeCapabilityClient nativeClient;
    private final AxContextSerializer serializer;
    private final InlineTextScrubber textScrubber;
    private final WindowSnapshotStore snapshotStore;

    public WindowObservationService(
            NativeCapabilityClient nativeClient,
            AxContextSerializer serializer,
            InlineTextScrubber textScrubber,
            WindowSnapshotStore snapshotStore) {
        this.nativeClient = nativeClient;
        this.serializer = serializer;
        this.textScrubber = textScrubber;
        this.snapshotStore = snapshotStore;
    }

    @SuppressWarnings("unchecked")
    public List<ObservableWindowSummary> listObservableWindows(String profileId) {
        CapabilityInvokeResponse resp =
                nativeClient.invoke(
                        new CapabilityInvokeRequest(
                                newReqId(),
                                "winlist_" + profileId,
                                "native.window.list@1",
                                null,
                                5000L,
                                InvocationScope.empty(),
                                Map.of()));
        enforceSuccess(resp);

        Object rawWindows = resp.result() == null ? null : resp.result().get("windows");
        if (!(rawWindows instanceof List<?> list)) {
            return List.of();
        }

        List<ObservableWindowSummary> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) {
                continue;
            }
            Map<String, Object> w = (Map<String, Object>) m;
            String bundleId = stringVal(w.get("bundleId"));
            String appName = stringVal(w.get("ownerName"));
            String title = stringVal(w.get("title"));
            boolean isMinimized = Boolean.TRUE.equals(w.get("isMinimized"));
            boolean isOnScreen = !Boolean.FALSE.equals(w.get("isOnScreen"));
            if (!isOnScreen || isMinimized) {
                continue;
            }
            if (WindowObservationPolicy.isSelfOrProtectedApp(bundleId, appName)) {
                continue;
            }
            if (appName.isBlank() && title.isBlank()) {
                continue;
            }
            Optional<String> sensitiveReason = WindowObservationPolicy.detectSensitiveTitle(title);
            out.add(
                    new ObservableWindowSummary(
                            intVal(w.get("windowId"), 0),
                            intVal(w.get("pid"), 0),
                            bundleId,
                            appName,
                            title,
                            Boolean.TRUE.equals(w.get("isFocused")),
                            isMinimized,
                            sensitiveReason.isPresent(),
                            sensitiveReason.orElse(null)));
        }
        return out;
    }

    public WindowSnapshotSummary captureSnapshot(
            String profileId, CaptureWindowSnapshotRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Snapshot request body is required.");
        }
        int delayMs =
                request.delayMs() == null
                        ? 0
                        : Math.max(0, Math.min(MAX_DELAY_MS, request.delayMs()));
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ConflictException("Snapshot capture wait was interrupted.");
            }
        }

        CapturedWindowContext captured =
                request.captureFocused() || request.windowId() == null
                        ? captureFocusedWindow(profileId)
                        : inspectLiveWindow(profileId, request.windowId());

        WindowSnapshotStore.StoredSnapshot stored =
                snapshotStore.save(
                        profileId,
                        captured.appName(),
                        captured.bundleId(),
                        captured.title(),
                        captured.redactedContext(),
                        captured.redactedItemCount(),
                        captured.sparseTextWarning(),
                        captured.sensitiveWarning(),
                        captured.sensitiveReason());
        return stored.summary();
    }

    public void deleteSnapshot(String profileId, String snapshotId) {
        if (!snapshotStore.delete(profileId, snapshotId)) {
            throw new ResourceNotFoundException("Snapshot '" + snapshotId + "' was not found.");
        }
    }

    public CapturedWindowContext inspectLiveWindow(String profileId, int windowId) {
        List<ObservableWindowSummary> windows = listAllRawWindowsFilteredCheck(profileId, windowId);
        ObservableWindowSummary target =
                windows.stream()
                        .filter(w -> w.windowId() == windowId)
                        .findFirst()
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "Window " + windowId + " is no longer open on screen."));
        return inspectResolvedWindow(profileId, target);
    }

    private CapturedWindowContext captureFocusedWindow(String profileId) {
        CapabilityInvokeResponse focusedResp =
                nativeClient.invoke(
                        new CapabilityInvokeRequest(
                                newReqId(),
                                "winfocus_" + profileId,
                                "native.window.focused@1",
                                null,
                                5000L,
                                InvocationScope.empty(),
                                Map.of()));
        enforceSuccess(focusedResp);
        Map<String, Object> w = focusedResp.result();
        if (w == null) {
            throw new ConflictException("No focused desktop window found to capture.");
        }
        String bundleId = stringVal(w.get("bundleId"));
        String appName = stringVal(w.get("ownerName"));
        String title = stringVal(w.get("title"));
        if (WindowObservationPolicy.isSelfOrProtectedApp(bundleId, appName)) {
            throw new CapabilityPolicyValidator.PolicyViolationException(
                    "Refused to capture Desktop Automation Platform or a protected password"
                            + " manager. Switch focus to the browser or document tab you want to"
                            + " compare.");
        }
        Optional<String> sensitive = WindowObservationPolicy.detectSensitiveTitle(title);
        ObservableWindowSummary target =
                new ObservableWindowSummary(
                        intVal(w.get("windowId"), 0),
                        intVal(w.get("pid"), 0),
                        bundleId,
                        appName,
                        title,
                        true,
                        Boolean.TRUE.equals(w.get("isMinimized")),
                        sensitive.isPresent(),
                        sensitive.orElse(null));
        return inspectResolvedWindow(profileId, target);
    }

    @SuppressWarnings("unchecked")
    private List<ObservableWindowSummary> listAllRawWindowsFilteredCheck(
            String profileId, int targetWindowId) {
        CapabilityInvokeResponse resp =
                nativeClient.invoke(
                        new CapabilityInvokeRequest(
                                newReqId(),
                                "wincheck_" + profileId,
                                "native.window.list@1",
                                null,
                                5000L,
                                InvocationScope.empty(),
                                Map.of()));
        enforceSuccess(resp);
        Object rawWindows = resp.result() == null ? null : resp.result().get("windows");
        if (!(rawWindows instanceof List<?> list)) {
            return List.of();
        }
        List<ObservableWindowSummary> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) {
                continue;
            }
            Map<String, Object> w = (Map<String, Object>) m;
            int wid = intVal(w.get("windowId"), 0);
            String bundleId = stringVal(w.get("bundleId"));
            String appName = stringVal(w.get("ownerName"));
            String title = stringVal(w.get("title"));
            if (wid == targetWindowId
                    && WindowObservationPolicy.isSelfOrProtectedApp(bundleId, appName)) {
                throw new CapabilityPolicyValidator.PolicyViolationException(
                        "Target window belongs to a protected password manager or security"
                                + " prompt.");
            }
            if (WindowObservationPolicy.isSelfOrProtectedApp(bundleId, appName)) {
                continue;
            }
            Optional<String> sensitive = WindowObservationPolicy.detectSensitiveTitle(title);
            result.add(
                    new ObservableWindowSummary(
                            wid,
                            intVal(w.get("pid"), 0),
                            bundleId,
                            appName,
                            title,
                            Boolean.TRUE.equals(w.get("isFocused")),
                            Boolean.TRUE.equals(w.get("isMinimized")),
                            sensitive.isPresent(),
                            sensitive.orElse(null)));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private CapturedWindowContext inspectResolvedWindow(
            String profileId, ObservableWindowSummary target) {
        List<String> allowedBundles =
                target.bundleId().isBlank() ? List.of() : List.of(target.bundleId());
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("pid", target.pid());
        args.put("windowId", target.windowId());
        args.put("maxDepth", BROWSER_AX_MAX_DEPTH);
        args.put("maxNodes", BROWSER_AX_MAX_NODES);
        args.put("compact", true);

        CapabilityInvokeResponse inspectResp =
                nativeClient.invoke(
                        new CapabilityInvokeRequest(
                                newReqId(),
                                "axsnap_" + profileId,
                                "native.ax.inspect@1",
                                null,
                                12000L,
                                new InvocationScope(allowedBundles, List.of()),
                                args));
        enforceSuccess(inspectResp);

        Map<String, Object> resultMap =
                inspectResp.result() == null ? Map.of() : inspectResp.result();
        Map<String, Object> root =
                resultMap.get("root") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        AxContextSerializer.SerializedAxContext serialized =
                serializer.serialize(root, AxContextSerializer.DEFAULT_MAX_CHARS);
        InlineTextScrubber.ScrubResult scrubbed = textScrubber.scrubWithCount(serialized.text());

        return new CapturedWindowContext(
                target.windowId(),
                target.appName(),
                target.bundleId(),
                target.title(),
                scrubbed.scrubbedText(),
                scrubbed.redactionCount(),
                serialized.sparseTextWarning(),
                target.sensitiveWarning(),
                target.sensitiveReason());
    }

    private static void enforceSuccess(CapabilityInvokeResponse resp) {
        if (resp.isSuccess()) {
            return;
        }
        CapabilityError err = resp.error();
        if (err == null) {
            throw new ConflictException("Native window observation failed.");
        }
        switch (err.code()) {
            case UNSAFE_TARGET_REJECTED ->
                    throw new CapabilityPolicyValidator.PolicyViolationException(err.message());
            case WINDOW_NOT_FOUND, TARGET_APP_NOT_RUNNING ->
                    throw new ResourceNotFoundException(err.message());
            case PERMISSION_DENIED -> throw new ConflictException(err.message());
            default -> throw new ConflictException(err.message());
        }
    }

    private static String newReqId() {
        return "win_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static String stringVal(Object raw) {
        return raw instanceof String s ? s : "";
    }

    private static int intVal(Object raw, int fallback) {
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    public record CapturedWindowContext(
            int windowId,
            String appName,
            String bundleId,
            String title,
            String redactedContext,
            int redactedItemCount,
            boolean sparseTextWarning,
            boolean sensitiveWarning,
            String sensitiveReason) {}
}
