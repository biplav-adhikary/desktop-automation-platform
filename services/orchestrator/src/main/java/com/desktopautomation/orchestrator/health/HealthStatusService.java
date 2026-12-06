package com.desktopautomation.orchestrator.health;

import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Reports the operational status of the local orchestrator service. */
@Service
public class HealthStatusService {

    private final String serviceName;
    private final String version;
    private final Clock clock;

    @Autowired
    public HealthStatusService(
            @Value("${spring.application.name:desktop-automation-orchestrator}") String serviceName,
            @Value("${orchestrator.version:0.1.0}") String version) {
        this(serviceName, version, Clock.systemUTC());
    }

    HealthStatusService(String serviceName, String version, Clock clock) {
        this.serviceName = serviceName;
        this.version = version;
        this.clock = clock;
    }

    public HealthStatusResponse currentStatus() {
        return new HealthStatusResponse("UP", serviceName, version, Instant.now(clock));
    }
}
