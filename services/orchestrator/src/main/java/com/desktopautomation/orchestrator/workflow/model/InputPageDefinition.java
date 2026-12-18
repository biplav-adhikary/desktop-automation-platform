package com.desktopautomation.orchestrator.workflow.model;

import java.util.List;

/** Declarative wizard page grouping inside {@link InputSchema}. */
public record InputPageDefinition(
        String id, String title, String subtitle, List<String> fieldNames) {

    public InputPageDefinition {
        fieldNames = fieldNames == null ? List.of() : List.copyOf(fieldNames);
    }
}
