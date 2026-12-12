package com.desktopautomation.orchestrator.llm.domain;

import java.util.Map;

/** Framework-neutral request passed to {@link ModelGateway}. */
public record ModelRequest(
        String systemPrompt,
        String userPrompt,
        Map<String, Object> outputSchema,
        double temperature,
        int maxOutputTokens,
        int timeoutSeconds) {

    public ModelRequest {
        outputSchema = outputSchema == null ? Map.of() : Map.copyOf(outputSchema);
        temperature = Math.max(0.0, Math.min(2.0, temperature));
        maxOutputTokens = maxOutputTokens <= 0 ? 2048 : Math.min(maxOutputTokens, 32768);
        timeoutSeconds = timeoutSeconds <= 0 ? 90 : Math.min(timeoutSeconds, 180);
    }
}
