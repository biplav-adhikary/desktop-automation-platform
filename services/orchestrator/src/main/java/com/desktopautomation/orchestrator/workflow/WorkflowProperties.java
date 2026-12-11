package com.desktopautomation.orchestrator.workflow;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration for discovering local workflow package directories. */
@ConfigurationProperties(prefix = "orchestrator.workflows")
public record WorkflowProperties(String directory) {}
