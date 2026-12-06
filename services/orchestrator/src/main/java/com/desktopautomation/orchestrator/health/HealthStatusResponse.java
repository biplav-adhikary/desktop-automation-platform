package com.desktopautomation.orchestrator.health;

import java.time.Instant;

/** Public health contract returned by {@code GET /api/v1/health}. */
public record HealthStatusResponse(
        String status, String service, String version, Instant timestamp) {}
