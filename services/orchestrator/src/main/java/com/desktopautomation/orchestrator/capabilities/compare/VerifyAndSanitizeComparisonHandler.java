package com.desktopautomation.orchestrator.capabilities.compare;

import com.desktopautomation.orchestrator.capabilities.compare.model.ComparisonReport;
import com.desktopautomation.orchestrator.capabilities.compare.model.ComparisonSourceMeta;
import com.desktopautomation.orchestrator.capabilities.compare.model.ReportConversationTurn;
import com.desktopautomation.orchestrator.capabilities.compare.model.ReportRevision;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministic verifier & sanitizer for {@code compare-and-decide}. Validates cited source IDs
 * against collected sources, sanitizes LLM-generated HTML+CSS via {@link HtmlReportSanitizer}, and
 * supplies a deterministic fallback card whenever the model emits empty or broken HTML.
 */
@Component
public class VerifyAndSanitizeComparisonHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.compare.verify_and_sanitize@1";
    public static final int DEFAULT_MAX_REFINEMENT_TURNS = 6;

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final List<String> DEFAULT_FOLLOWUP_SUGGESTIONS =
            List.of(
                    "Highlight hidden fees and drawbacks side by side",
                    "Recommend the best budget vs best overall option",
                    "Summarize key differences in 3 quick bullets");

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Verify source citations and sanitize comparison report HTML/CSS.");

    private final HtmlReportSanitizer htmlSanitizer;
    private final ObjectMapper objectMapper;

    public VerifyAndSanitizeComparisonHandler(
            HtmlReportSanitizer htmlSanitizer, ObjectMapper objectMapper) {
        this.htmlSanitizer = htmlSanitizer;
        this.objectMapper = objectMapper;
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        Map<String, Object> prepared = asMap(arguments.get("prepared"));
        Map<String, Object> llmBasic = asMap(arguments.get("llmBasicResult"));
        Map<String, Object> llmCreative = asMap(arguments.get("llmCreativeResult"));
        Map<String, Object> llmStep = !llmCreative.isEmpty() ? llmCreative : llmBasic;

        ComparisonReport report =
                buildVerifiedReport(
                        null, prepared, llmStep, List.of(), 0, DEFAULT_MAX_REFINEMENT_TURNS);
        return objectMapper.convertValue(report, MAP_TYPE);
    }

    @SuppressWarnings("unchecked")
    public ComparisonReport buildVerifiedReport(
            String existingReportId,
            Map<String, Object> prepared,
            Map<String, Object> llmStep,
            List<ReportConversationTurn> conversation,
            int turnCount,
            int maxTurns) {
        return buildVerifiedReport(
                existingReportId,
                prepared,
                llmStep,
                conversation,
                List.of(),
                null,
                turnCount,
                maxTurns);
    }

    @SuppressWarnings("unchecked")
    public ComparisonReport buildVerifiedReport(
            String existingReportId,
            Map<String, Object> prepared,
            Map<String, Object> llmStep,
            List<ReportConversationTurn> conversation,
            List<ReportRevision> priorRevisions,
            String revisionPrompt,
            int turnCount,
            int maxTurns) {
        String decisionCategory = stringVal(prepared.get("decisionCategory"), "Custom Decision");
        String reportStyle = ComparePromptBuilder.normalizeReportStyle(prepared.get("reportStyle"));
        String themeMode = ComparePromptBuilder.normalizeThemeMode(prepared.get("themeMode"));
        int totalRedacted = intVal(prepared.get("totalRedactedItems"), 0);

        List<ComparisonSourceMeta> sources = extractSources(prepared.get("sources"));
        Set<String> validSourceIds = new LinkedHashSet<>();
        for (ComparisonSourceMeta s : sources) {
            validSourceIds.add(s.sourceId());
        }

        List<String> warnings = new ArrayList<>(asStringList(prepared.get("warnings")));

        Map<String, Object> structured = asMap(llmStep.get("structured"));
        String title = stringVal(structured.get("title"), decisionCategory + " Comparison Report");
        String verdictSummary =
                stringVal(
                        structured.get("verdictSummary"),
                        "Comparison synthesized across " + sources.size() + " local sources.");

        List<String> rawCitations = asStringList(structured.get("citedSourceIds"));
        List<String> validCitations = new ArrayList<>();
        int droppedInvalid = 0;
        for (String id : rawCitations) {
            if (validSourceIds.contains(id)) {
                if (!validCitations.contains(id)) {
                    validCitations.add(id);
                }
            } else {
                droppedInvalid++;
            }
        }
        if (validCitations.isEmpty()) {
            validCitations.addAll(validSourceIds);
        }
        if (droppedInvalid > 0) {
            warnings.add(
                    "Filtered "
                            + droppedInvalid
                            + " unrecognized source citation(s) not matching captured windows/files.");
        }

        for (String llmWarning : asStringList(structured.get("warnings"))) {
            if (!warnings.contains(llmWarning)) {
                warnings.add(llmWarning);
            }
        }

        String rawHtml = stringVal(structured.get("html"), "");
        HtmlReportSanitizer.SanitizedHtmlResult sanitized = htmlSanitizer.sanitize(rawHtml);

        boolean fallbackUsed = sanitized.emptyOrBroken();
        String finalHtml;
        if (fallbackUsed) {
            List<ComparisonSourceMeta> citedMetas =
                    sources.stream().filter(s -> validCitations.contains(s.sourceId())).toList();
            finalHtml =
                    ComparePromptBuilder.buildFallbackHtml(
                            title, verdictSummary, warnings, citedMetas, themeMode);
            warnings.add(
                    "Model returned empty or incomplete HTML; rendered a deterministic verified"
                            + " fallback card instead.");
        } else {
            finalHtml = sanitized.sanitizedHtml();
        }

        if (sanitized.strippedCount() > 0) {
            warnings.add(
                    "HTML/CSS Sanitizer stripped "
                            + sanitized.strippedCount()
                            + " disallowed attribute/element/CSS rule(s).");
        }

        List<String> suggestions = asStringList(structured.get("suggestions"));
        if (suggestions.isEmpty()) {
            suggestions = DEFAULT_FOLLOWUP_SUGGESTIONS;
        }

        String reportId =
                existingReportId != null && !existingReportId.isBlank()
                        ? existingReportId
                        : "cmp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        String modelId = nullableString(llmStep.get("modelId"));
        Long latencyMs = nullableLong(llmStep.get("latencyMs"));

        List<ReportRevision> updatedRevisions =
                priorRevisions == null ? new ArrayList<>() : new ArrayList<>(priorRevisions);
        updatedRevisions.add(
                new ReportRevision(
                        updatedRevisions.size() + 1,
                        revisionPrompt,
                        title,
                        verdictSummary,
                        finalHtml,
                        fallbackUsed,
                        validCitations,
                        warnings,
                        suggestions,
                        Instant.now(),
                        modelId,
                        latencyMs));

        return new ComparisonReport(
                true,
                reportId,
                decisionCategory,
                reportStyle,
                themeMode,
                title,
                verdictSummary,
                finalHtml,
                fallbackUsed,
                sanitized.strippedCount(),
                validCitations,
                droppedInvalid,
                totalRedacted,
                sources,
                warnings,
                conversation,
                suggestions,
                updatedRevisions,
                turnCount,
                maxTurns,
                nullableString(llmStep.get("providerId")),
                modelId,
                nullableString(llmStep.get("locality")),
                nullableInt(llmStep.get("inputTokens")),
                nullableInt(llmStep.get("outputTokens")),
                latencyMs);
    }

    private List<ComparisonSourceMeta> extractSources(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<ComparisonSourceMeta> out = new ArrayList<>();
        for (Object item : list) {
            try {
                out.add(objectMapper.convertValue(item, ComparisonSourceMeta.class));
            } catch (IllegalArgumentException ignored) {
                // Skip malformed entry
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object raw) {
        return raw instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static List<String> asStringList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s && !s.isBlank()) {
                out.add(s.trim());
            }
        }
        return out;
    }

    private static String stringVal(Object raw, String fallback) {
        return raw instanceof String s && !s.isBlank() ? s.trim() : fallback;
    }

    private static String nullableString(Object raw) {
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private static int intVal(Object raw, int fallback) {
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    private static Integer nullableInt(Object raw) {
        return raw instanceof Number n ? n.intValue() : null;
    }

    private static Long nullableLong(Object raw) {
        return raw instanceof Number n ? n.longValue() : null;
    }
}
