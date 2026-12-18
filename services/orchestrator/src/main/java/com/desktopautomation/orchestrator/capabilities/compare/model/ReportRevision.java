package com.desktopautomation.orchestrator.capabilities.compare.model;

import java.time.Instant;
import java.util.List;

/** Single immutable version of a synthesized comparison report (v1 = initial, v2+ = follow-ups). */
public record ReportRevision(
        int revisionNumber,
        String prompt,
        String title,
        String verdictSummary,
        String sanitizedHtml,
        boolean fallbackHtmlUsed,
        List<String> citedSourceIds,
        List<String> warnings,
        List<String> suggestions,
        Instant createdAt,
        String modelId,
        Long latencyMs) {

    public ReportRevision {
        citedSourceIds = citedSourceIds == null ? List.of() : List.copyOf(citedSourceIds);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
    }
}
