package com.desktopautomation.orchestrator.diagnostics;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated local API for inspecting and toggling orchestrator diagnostic logging levels. */
@RestController
@RequestMapping("/api/v1/system/logging")
public class SystemLoggingController {

    private final SystemLoggingService systemLoggingService;

    public SystemLoggingController(SystemLoggingService systemLoggingService) {
        this.systemLoggingService = systemLoggingService;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public LoggingConfigResponse getLoggingConfig() {
        return systemLoggingService.currentConfig();
    }

    @PutMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public LoggingConfigResponse updateLoggingConfig(
            @RequestBody UpdateLoggingConfigRequest request) {
        boolean enabled = request != null && request.diagnosticLoggingEnabled();
        return systemLoggingService.updateDiagnosticLogging(enabled);
    }
}
