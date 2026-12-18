package com.desktopautomation.orchestrator.execution.domain;

import java.util.Map;

/**
 * Dependency-inversion port allowing workflow-specific capability packs (such as {@code
 * capabilities/compare}) to handle post-execution conversational report refinement on {@code
 * SUCCEEDED} runs while keeping core {@code execution} decoupled from concrete workflow packs.
 */
public interface ReportRefinerPort {

    String workflowId();

    ReportRefinementOutput refine(ReportRefinementInput input);

    record ReportRefinementInput(
            String profileId,
            String executionId,
            String instruction,
            Map<String, Object> inputs,
            Map<String, Object> checkpointSteps,
            Map<String, Object> currentSummary,
            int nextTurnNumber,
            int maxTurns) {}

    record ReportRefinementOutput(
            Map<String, Object> updatedReport,
            Map<String, Object> updatedSummary,
            String eventMessage,
            Map<String, Object> eventDetails) {}
}
