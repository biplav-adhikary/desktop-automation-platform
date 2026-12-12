package com.desktopautomation.orchestrator.capabilities.aiorganizer.model;

import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationPlan;
import java.util.List;

/** Response payload returned after refining a pending {@link OrganizationPlan} with AI. */
public record PlanRefinementResponse(
        String executionId,
        String approvalId,
        OrganizationPlan plan,
        List<PlanConversationTurn> conversation,
        List<String> suggestions,
        PlanDiffSummary diff,
        int turnCount,
        int maxTurns) {

    public PlanRefinementResponse {
        conversation = conversation == null ? List.of() : List.copyOf(conversation);
        suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
    }
}
