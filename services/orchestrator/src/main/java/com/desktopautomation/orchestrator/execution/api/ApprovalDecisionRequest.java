package com.desktopautomation.orchestrator.execution.api;

import com.desktopautomation.orchestrator.execution.domain.ApprovalDecision;
import java.util.Map;

/**
 * Request payload for {@code POST /api/v1/executions/{id}/approvals/{approvalId}}, supporting
 * optional user overrides (e.g., category reclassifications or excluded operations) before apply.
 */
public record ApprovalDecisionRequest(
        ApprovalDecision decision, String note, Map<String, Object> overrides) {

    public ApprovalDecisionRequest {
        overrides = overrides == null ? Map.of() : Map.copyOf(overrides);
    }

    public ApprovalDecisionRequest(ApprovalDecision decision, String note) {
        this(decision, note, Map.of());
    }
}
