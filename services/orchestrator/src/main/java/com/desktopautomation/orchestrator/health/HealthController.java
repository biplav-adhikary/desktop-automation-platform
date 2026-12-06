package com.desktopautomation.orchestrator.health;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposes local health diagnostics for the Tauri host process. */
@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final HealthStatusService healthStatusService;

    public HealthController(HealthStatusService healthStatusService) {
        this.healthStatusService = healthStatusService;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public HealthStatusResponse health() {
        return healthStatusService.currentStatus();
    }
}
