package com.desktopautomation.orchestrator.llm.domain;

/** Result of a live model connectivity test from Settings. */
public record ModelConnectionTestResult(
        boolean reachable,
        String providerId,
        String modelId,
        ModelLocality locality,
        long latencyMs,
        String errorCode,
        String message,
        String recoveryHint) {}
