package com.desktopautomation.orchestrator.engine.api;

import com.desktopautomation.orchestrator.engine.domain.EngineDiagnosticsService;
import com.desktopautomation.orchestrator.engine.domain.ExecutionEvent;
import com.desktopautomation.orchestrator.engine.domain.ExecutionEventHub;
import com.desktopautomation.orchestrator.engine.domain.WindowObservationService;
import com.desktopautomation.orchestrator.platform.profile.ProfileResolver;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin HTTP controller exposing read-only execution engine status, recent execution events, and
 * privacy-filtered window observation endpoints to the authenticated desktop UI boundary.
 */
@RestController
@RequestMapping("/api/v1/engine")
public class EngineController {

    private final EngineDiagnosticsService diagnosticsService;
    private final ExecutionEventHub eventHub;
    private final WindowObservationService windowObservationService;
    private final ProfileResolver profileResolver;

    public EngineController(
            EngineDiagnosticsService diagnosticsService,
            ExecutionEventHub eventHub,
            WindowObservationService windowObservationService,
            ProfileResolver profileResolver) {
        this.diagnosticsService = diagnosticsService;
        this.eventHub = eventHub;
        this.windowObservationService = windowObservationService;
        this.profileResolver = profileResolver;
    }

    @GetMapping("/status")
    public EngineStatusResponse status() {
        return diagnosticsService.currentStatus();
    }

    @GetMapping("/events")
    public List<ExecutionEvent> events(@RequestParam(defaultValue = "0") long afterSequence) {
        return eventHub.recentEvents(afterSequence);
    }

    @GetMapping("/windows")
    public List<ObservableWindowSummary> listObservableWindows(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return windowObservationService.listObservableWindows(profileId);
    }

    @PostMapping("/windows/snapshot")
    public WindowSnapshotSummary captureWindowSnapshot(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @RequestBody(required = false) CaptureWindowSnapshotRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        CaptureWindowSnapshotRequest effective =
                request == null ? new CaptureWindowSnapshotRequest(null, true, 0) : request;
        return windowObservationService.captureSnapshot(profileId, effective);
    }

    @DeleteMapping("/windows/snapshot/{snapshotId}")
    public ResponseEntity<Void> deleteWindowSnapshot(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String snapshotId) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        windowObservationService.deleteSnapshot(profileId, snapshotId);
        return ResponseEntity.noContent().build();
    }
}
