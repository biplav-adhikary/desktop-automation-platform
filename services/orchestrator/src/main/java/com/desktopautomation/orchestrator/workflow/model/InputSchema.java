package com.desktopautomation.orchestrator.workflow.model;

import java.util.List;

/** Declarative input schema allowing any client (desktop, CLI, mobile) to collect inputs. */
public record InputSchema(
        List<InputFieldDefinition> fields, String uiLayout, List<InputPageDefinition> pages) {

    public InputSchema {
        fields = fields == null ? List.of() : List.copyOf(fields);
        uiLayout = uiLayout == null || uiLayout.isBlank() ? "FORM" : uiLayout.trim();
        pages = pages == null ? List.of() : List.copyOf(pages);
    }

    public InputSchema(List<InputFieldDefinition> fields) {
        this(fields, "FORM", List.of());
    }

    public static InputSchema empty() {
        return new InputSchema(List.of(), "FORM", List.of());
    }
}
