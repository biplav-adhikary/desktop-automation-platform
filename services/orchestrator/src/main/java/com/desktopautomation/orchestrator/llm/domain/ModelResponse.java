package com.desktopautomation.orchestrator.llm.domain;

import java.util.Map;

/** Normalized response from {@link ModelGateway} without leaking provider SDK types. */
public record ModelResponse(
        String providerId,
        String modelId,
        ModelLocality locality,
        String rawText,
        Map<String, Object> structuredJson,
        Integer inputTokens,
        Integer outputTokens,
        long latencyMs) {

    public ModelResponse {
        structuredJson = structuredJson == null ? Map.of() : Map.copyOf(structuredJson);
    }
}
