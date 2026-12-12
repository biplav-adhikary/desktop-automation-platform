package com.desktopautomation.orchestrator.platform.nativeclient;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Connection properties for the Rust native execution capability server. */
@ConfigurationProperties(prefix = "orchestrator.native")
public record NativeClientProperties(
        String baseUrl, String token, long connectTimeoutMs, long requestTimeoutMs) {

    public NativeClientProperties {
        if (connectTimeoutMs <= 0) {
            connectTimeoutMs = 2000L;
        }
        if (requestTimeoutMs <= 0) {
            requestTimeoutMs = 15000L;
        }
    }

    public boolean isConfigured() {
        return baseUrl != null && !baseUrl.isBlank() && token != null && !token.isBlank();
    }
}
