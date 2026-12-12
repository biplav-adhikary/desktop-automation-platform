package com.desktopautomation.orchestrator.platform.persistence;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Local SQLite database path configuration. */
@ConfigurationProperties(prefix = "orchestrator.persistence")
public record SqlitePersistenceProperties(String dbPath) {}
