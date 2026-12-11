package com.desktopautomation.orchestrator.workflow.model;

import java.util.List;

/** Declarative input schema allowing any client (desktop, CLI, mobile) to collect inputs. */
public record InputSchema(List<InputFieldDefinition> fields) {

    public InputSchema {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }

    public static InputSchema empty() {
        return new InputSchema(List.of());
    }
}
