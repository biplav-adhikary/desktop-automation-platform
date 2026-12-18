package com.desktopautomation.orchestrator.capabilities.compare.model;

import java.time.Instant;
import java.util.List;

/** Single user or assistant turn recorded during post-execution comparison refinement. */
public record ReportConversationTurn(
        String turnId, String role, String message, Instant timestamp, List<String> suggestions) {

    public ReportConversationTurn {
        suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
    }
}
