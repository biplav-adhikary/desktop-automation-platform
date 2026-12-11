package com.desktopautomation.orchestrator.persistence;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Local SQLite database path configuration. */
@ConfigurationProperties(prefix = "orchestrator.persistence")
public record SqlitePersistenceProperties(String dbPath) {}
