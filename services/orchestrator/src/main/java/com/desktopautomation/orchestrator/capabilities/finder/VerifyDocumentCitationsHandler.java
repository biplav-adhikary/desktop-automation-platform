package com.desktopautomation.orchestrator.capabilities.finder;

import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Deterministically verifies every LLM-cited document ID against the canonical scanned candidate
 * index, eliminating hallucinated file paths and assembling the final ranked search result.
 */
@Component
public class VerifyDocumentCitationsHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.document_finder.verify@1";

    @Override
    public CapabilityDescriptor descriptor() {
        return new CapabilityDescriptor(
                CAPABILITY_ID,
                ExecutionStrategy.HEADLESS,
                false,
                EffectClass.READ,
                "Verify every LLM document citation against scanned filesystem entries and filter"
                        + " hallucinations.");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        String query = arguments.get("query") == null ? "" : String.valueOf(arguments.get("query"));
        int maxResults = parseMaxResults(arguments.get("maxResults"));
        String rootDirectory =
                arguments.get("rootDirectory") == null
                        ? ""
                        : String.valueOf(arguments.get("rootDirectory"));
        List<Map<String, Object>> scannedEntries =
                SelectExtractTargetsHandler.castMapList(arguments.get("scannedEntries"));

        Map<String, Object> prepared =
                arguments.get("prepared") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();
        Map<String, Map<String, Object>> candidateIndex =
                prepared.get("candidateIndex") instanceof Map<?, ?> m
                        ? (Map<String, Map<String, Object>>) m
                        : Map.of();

        Map<String, Object> llmStep =
                arguments.get("llmResult") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();
        Map<String, Object> structured =
                llmStep.get("structured") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();

        List<Map<String, Object>> rawMatches =
                SelectExtractTargetsHandler.castMapList(structured.get("matches"));

        List<Map<String, Object>> verifiedMatches = new ArrayList<>();
        Set<String> seenDocIds = new HashSet<>();
        int hallucinatedCount = 0;

        for (Map<String, Object> raw : rawMatches) {
            String docId = SelectExtractTargetsHandler.asString(raw.get("docId"));
            if (docId == null || docId.isBlank()) {
                hallucinatedCount++;
                continue;
            }
            String normalizedId = docId.trim().toUpperCase(Locale.ROOT);
            Map<String, Object> canonical = candidateIndex.get(normalizedId);
            if (canonical == null) {
                hallucinatedCount++;
                continue;
            }
            if (!seenDocIds.add(normalizedId)) {
                continue;
            }

            int score = clampScore(raw.get("relevanceScore"));
            String confidence = normalizeConfidence(raw.get("confidence"), score);
            String summary =
                    safeText(raw.get("summary"), "Matched document based on content and metadata.");
            String reason = safeText(raw.get("reason"), "Relevant to your search query.");
            List<String> excerpts = extractExcerpts(raw.get("matchedExcerpts"));

            Map<String, Object> verified = new LinkedHashMap<>();
            verified.put("docId", normalizedId);
            verified.put("path", canonical.get("path"));
            verified.put("relativePath", canonical.get("relativePath"));
            verified.put("fileName", canonical.get("fileName"));
            verified.put("sizeBytes", canonical.get("sizeBytes"));
            verified.put("modifiedEpochMs", canonical.get("modifiedEpochMs"));
            verified.put("mimeType", canonical.get("mimeType"));
            verified.put("extractionMethod", canonical.get("extractionMethod"));
            verified.put("relevanceScore", score);
            verified.put("confidence", confidence);
            verified.put("summary", summary);
            verified.put("reason", reason);
            verified.put("matchedExcerpts", excerpts);
            verifiedMatches.add(verified);
        }

        verifiedMatches.sort(
                Comparator.comparingInt((Map<String, Object> m) ->
                                ((Number) m.get("relevanceScore")).intValue())
                        .reversed());

        if (verifiedMatches.size() > maxResults) {
            verifiedMatches = new ArrayList<>(verifiedMatches.subList(0, maxResults));
        }

        for (int i = 0; i < verifiedMatches.size(); i++) {
            verifiedMatches.get(i).put("rank", i + 1);
        }

        List<Map<String, Object>> warnings =
                new ArrayList<>(SelectExtractTargetsHandler.castMapList(prepared.get("warnings")));
        if (hallucinatedCount > 0) {
            warnings.add(
                    Map.of(
                            "code",
                            "HALLUCINATED_CITATIONS_FILTERED",
                            "message",
                            "Filtered "
                                    + hallucinatedCount
                                    + " unverified citation(s) that did not match scanned files."));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("verified", true);
        result.put("query", query);
        result.put("rootDirectory", rootDirectory);
        result.put("totalScanned", scannedEntries.size());
        result.put("candidatesEvaluated", candidateIndex.size());
        result.put("hallucinationsFiltered", hallucinatedCount);
        result.put("providerId", llmStep.get("providerId"));
        result.put("modelId", llmStep.get("modelId"));
        result.put("locality", llmStep.get("locality"));
        result.put("inputTokens", llmStep.get("inputTokens"));
        result.put("outputTokens", llmStep.get("outputTokens"));
        result.put("latencyMs", llmStep.get("latencyMs"));
        result.put("matches", verifiedMatches);
        result.put("warnings", warnings);
        return result;
    }

    private static int parseMaxResults(Object raw) {
        if (raw instanceof Number n) {
            return Math.max(1, Math.min(20, n.intValue()));
        }
        if (raw instanceof String s) {
            try {
                return Math.max(1, Math.min(20, Integer.parseInt(s.trim())));
            } catch (NumberFormatException ignored) {
                return 5;
            }
        }
        return 5;
    }

    private static int clampScore(Object raw) {
        if (raw instanceof Number n) {
            return Math.max(0, Math.min(100, (int) Math.round(n.doubleValue())));
        }
        if (raw instanceof String s) {
            try {
                return Math.max(0, Math.min(100, (int) Math.round(Double.parseDouble(s.trim()))));
            } catch (NumberFormatException ignored) {
                return 50;
            }
        }
        return 50;
    }

    private static String normalizeConfidence(Object raw, int score) {
        if (raw instanceof String s) {
            String up = s.trim().toUpperCase(Locale.ROOT);
            if ("HIGH".equals(up) || "MEDIUM".equals(up) || "LOW".equals(up)) {
                return up;
            }
        }
        if (score >= 75) {
            return "HIGH";
        }
        if (score >= 45) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private static String safeText(Object raw, String fallback) {
        if (raw == null) {
            return fallback;
        }
        String text = String.valueOf(raw).trim();
        if (text.isBlank()) {
            return fallback;
        }
        return text.length() > 500 ? text.substring(0, 500) + "..." : text;
    }

    private static List<String> extractExcerpts(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item != null) {
                String text = String.valueOf(item).trim();
                if (!text.isBlank()) {
                    out.add(text.length() > 240 ? text.substring(0, 240) + "..." : text);
                }
            }
            if (out.size() >= 3) {
                break;
            }
        }
        return out;
    }
}
