package com.desktopautomation.orchestrator.capabilities.aiorganizer.model;

import java.util.List;

/** Concise summary of what changed between two successive organization plan drafts. */
public record PlanDiffSummary(
        int foldersAdded,
        int foldersRemoved,
        int filesReassigned,
        int filesRenamed,
        List<String> changedOpIds,
        String summaryText) {

    public PlanDiffSummary {
        changedOpIds = changedOpIds == null ? List.of() : List.copyOf(changedOpIds);
        summaryText = summaryText == null ? "" : summaryText;
    }
}
