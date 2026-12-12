package com.desktopautomation.orchestrator.workflow.model;

import java.util.Map;

/** Declarative step node inside a {@link WorkflowPackage}. */
public record WorkflowStep(
        String id,
        String name,
        StepType type,
        String capabilityId,
        Map<String, Object> arguments,
        ConditionExpression expression,
        String onTrue,
        String onFalse,
        String prompt,
        Map<String, Object> impact,
        VerifyAssertion assertion,
        String systemPrompt,
        String userPromptTemplate,
        Map<String, Object> outputSchema,
        Double temperature,
        Integer maxOutputTokens,
        String next) {

    public WorkflowStep {
        arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
        impact = impact == null ? Map.of() : Map.copyOf(impact);
        outputSchema = outputSchema == null ? Map.of() : Map.copyOf(outputSchema);
    }
}
