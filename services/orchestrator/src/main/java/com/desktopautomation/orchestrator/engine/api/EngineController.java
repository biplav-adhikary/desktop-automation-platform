package com.desktopautomation.orchestrator.engine.api;

import com.desktopautomation.orchestrator.engine.domain.EngineDiagnosticsService;
import com.desktopautomation.orchestrator.engine.domain.ExecutionEvent;
import com.desktopautomation.orchestrator.engine.domain.ExecutionEventHub;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin HTTP controller exposing read-only execution engine status and recent execution events to
 * the authenticated desktop UI boundary.
 */
@RestController
@RequestMapping("/api/v1/engine")
public class EngineController {

    private final EngineDiagnosticsService diagnosticsService;
    private final ExecutionEventHub eventHub;

    public EngineController(
            EngineDiagnosticsService diagnosticsService, ExecutionEventHub eventHub) {
        this.diagnosticsService = diagnosticsService;
        this.eventHub = eventHub;
    }

    @GetMapping("/status")
    public EngineStatusResponse status() {
        return diagnosticsService.currentStatus();
    }

    @GetMapping("/events")
    public List<ExecutionEvent> events(@RequestParam(defaultValue = "0") long afterSequence) {
        return eventHub.recentEvents(afterSequence);
    }
}
