package com.desktopautomation.orchestrator.workflow.model;

import java.util.List;

/** Semantic input field declaration inside a workflow's {@link InputSchema}. */
public record InputFieldDefinition(
        String name,
        String label,
        InputFieldType type,
        boolean required,
        String description,
        Object defaultValue,
        List<String> options) {

    public InputFieldDefinition {
        options = options == null ? List.of() : List.copyOf(options);
    }
}
