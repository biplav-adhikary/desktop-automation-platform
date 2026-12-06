package com.desktopautomation.orchestrator.health;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class HealthStatusServiceTest {

    @Test
    void returnsUpStatusWithExpectedMetadataAndTimestamp() {
        Instant fixedInstant = Instant.parse("2026-12-06T10:30:00Z");
        Clock fixedClock = Clock.fixed(fixedInstant, ZoneOffset.UTC);
        HealthStatusService service =
                new HealthStatusService("desktop-automation-orchestrator", "0.1.0", fixedClock);

        HealthStatusResponse status = service.currentStatus();

        assertThat(status.status()).isEqualTo("UP");
        assertThat(status.service()).isEqualTo("desktop-automation-orchestrator");
        assertThat(status.version()).isEqualTo("0.1.0");
        assertThat(status.timestamp()).isEqualTo(fixedInstant);
    }
}
