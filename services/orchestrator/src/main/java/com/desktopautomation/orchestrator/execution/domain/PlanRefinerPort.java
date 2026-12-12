package com.desktopautomation.orchestrator.execution.domain;

import java.util.Map;

/**
 * Dependency-inversion port allowing workflow-specific capability packs (such as {@code
 * capabilities/aiorganizer}) to handle conversational plan refinement while keeping core {@code
 * execution} strictly decoupled from concrete workflow capabilities.
 */
public interface PlanRefinerPort {

    /** Workflow ID handled by this refiner (for example {@code ai-folder-organizer}). */
    String workflowId();

    /** Refines a pending organization plan using a user's natural-language instruction. */
    RefinementOutput refine(RefinementInput input);

    record RefinementInput(
            String profileId,
            String executionId,
            String approvalId,
            String instruction,
            Map<String, Object> inputs,
            Map<String, Object> checkpointSteps,
            Map<String, Object> currentApprovalImpact,
            int nextTurnNumber,
            int maxTurns) {}

    record RefinementOutput(
            Map<String, Object> updatedPlan,
            Map<String, Object> updatedApprovalImpact,
            Map<String, Object> responsePayload,
            String eventMessage,
            Map<String, Object> eventDetails) {}
}
