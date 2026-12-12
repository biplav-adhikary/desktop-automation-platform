package com.desktopautomation.orchestrator.platform.security;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Security configuration for authenticating local IPC requests. */
@ConfigurationProperties(prefix = "orchestrator.security")
public record OrchestratorSecurityProperties(
        String sessionToken, boolean requireSessionToken, List<String> allowedOrigins) {

    public OrchestratorSecurityProperties {
        allowedOrigins =
                allowedOrigins == null
                        ? List.of(
                                "tauri://localhost",
                                "http://tauri.localhost",
                                "https://tauri.localhost")
                        : List.copyOf(allowedOrigins);
    }
}
