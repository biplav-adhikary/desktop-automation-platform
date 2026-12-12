package com.desktopautomation.orchestrator.capabilities.aiorganizer.model;

import java.time.Instant;
import java.util.List;

/** Single conversational turn stored durably inside an approval's {@code impact.conversation}. */
public record PlanConversationTurn(
        String turnId,
        String role,
        String message,
        Instant timestamp,
        PlanDiffSummary diffSummary,
        List<String> suggestions) {

    public PlanConversationTurn {
        suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
    }
}
