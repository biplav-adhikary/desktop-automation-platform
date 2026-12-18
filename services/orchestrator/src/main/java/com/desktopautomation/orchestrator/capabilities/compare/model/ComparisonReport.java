package com.desktopautomation.orchestrator.capabilities.compare.model;

import java.util.List;

/**
 * Verified, HTML-sanitized comparison report persisted in execution results and rendered safely.
 */
public record ComparisonReport(
        boolean verified,
        String reportId,
        String decisionCategory,
        String reportStyle,
        String themeMode,
        String title,
        String verdictSummary,
        String sanitizedHtml,
        boolean fallbackHtmlUsed,
        int sanitizedElementsStripped,
        List<String> citedSourceIds,
        int droppedInvalidCitations,
        int totalRedactedItems,
        List<ComparisonSourceMeta> sources,
        List<String> warnings,
        List<ReportConversationTurn> conversation,
        List<String> suggestions,
        List<ReportRevision> revisions,
        int turnCount,
        int maxTurns,
        String providerId,
        String modelId,
        String locality,
        Integer inputTokens,
        Integer outputTokens,
        Long latencyMs) {

    public ComparisonReport {
        citedSourceIds = citedSourceIds == null ? List.of() : List.copyOf(citedSourceIds);
        sources = sources == null ? List.of() : List.copyOf(sources);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        conversation = conversation == null ? List.of() : List.copyOf(conversation);
        suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
        revisions = revisions == null ? List.of() : List.copyOf(revisions);
    }
}
