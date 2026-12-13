package com.desktopautomation.orchestrator.capabilities.audit;

import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AiAuditBrief;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.VersionSprawlAdvice;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministically validates the optional AI Executive Audit Brief (Spec 0006), resolving every
 * {@code fileId} citation against the canonical scanned {@code fileIndex} and stripping any
 * hallucinated file references before persisting to the execution checkpoint.
 */
@Component
public class FolderAuditVerifyAiHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.folder_audit.verify_ai@1";

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Verify optional AI audit synthesis JSON and strip any hallucinated fileId"
                            + " citations.");

    private final ObjectMapper objectMapper;

    public FolderAuditVerifyAiHandler(ObjectMapper objectMapper) {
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
        Map<String, Map<String, Object>> fileIndex =
                prepared.get("fileIndex") instanceof Map<?, ?> m
                        ? (Map<String, Map<String, Object>>) m
                        : Map.of();
        int redactedCount =
                prepared.get("redactedFilesCount") instanceof Number n ? n.intValue() : 0;

        Map<String, Object> llmStep = asMap(arguments.get("llmResult"));
        Map<String, Object> structured = asMap(llmStep.get("structured"));

        String providerId = stringVal(llmStep.get("providerId"), "unknown");
        String modelId = stringVal(llmStep.get("modelId"), "unknown");
        String locality = stringVal(llmStep.get("locality"), "CLOUD");

        String executiveSummary =
                safeText(
                        structured.get("executiveSummary"),
                        "Workspace audit synthesis completed based on scanned folder metadata.",
                        600);
        List<String> workspaceThemes = extractStringList(structured.get("workspaceThemes"), 6, 80);
        List<String> cleanupRecommendations =
                extractStringList(structured.get("cleanupRecommendations"), 6, 240);
        String suggestedFolderStrategy =
                safeText(
                        structured.get("suggestedFolderStrategy"),
                        "Standard category folders with a dedicated Archive folder for stale items.",
                        360);

        int droppedCitations = 0;
        List<VersionSprawlAdvice> verifiedAdvice = new ArrayList<>();

        for (Map<String, Object> rawAdvice : asMapList(structured.get("versionSprawlAdvice"))) {
            String keepId = normalizeFileId(rawAdvice.get("recommendedKeepFileId"));
            Map<String, Object> keepCanonical = keepId == null ? null : fileIndex.get(keepId);
            if (keepCanonical == null) {
                droppedCitations++;
                continue;
            }
            String keepPath = stringVal(keepCanonical.get("path"), "");
            String keepName = stringVal(keepCanonical.get("name"), "");

            Set<String> reviewPaths = new LinkedHashSet<>();
            Object rawReviewIds = rawAdvice.get("reviewFileIds");
            if (rawReviewIds instanceof List<?> list) {
                for (Object item : list) {
                    String fid = normalizeFileId(item);
                    Map<String, Object> canonical = fid == null ? null : fileIndex.get(fid);
                    if (canonical == null) {
                        droppedCitations++;
                        continue;
                    }
                    String p = stringVal(canonical.get("path"), "");
                    if (!p.isBlank() && !p.equals(keepPath)) {
                        reviewPaths.add(p);
                    }
                }
            }

            if (reviewPaths.isEmpty()) {
                continue;
            }

            String label = safeText(rawAdvice.get("groupLabel"), keepName, 100);
            String rationale =
                    safeText(
                            rawAdvice.get("rationale"),
                            "Recommended canonical version based on filename and recency.",
                            240);
            verifiedAdvice.add(
                    new VersionSprawlAdvice(
                            label, keepPath, keepName, List.copyOf(reviewPaths), rationale));
            if (verifiedAdvice.size() >= 8) {
                break;
            }
        }

        AiAuditBrief brief =
                new AiAuditBrief(
                        true,
                        providerId,
                        modelId,
                        locality,
                        executiveSummary,
                        workspaceThemes,
                        List.copyOf(verifiedAdvice),
                        cleanupRecommendations,
                        suggestedFolderStrategy,
                        droppedCitations,
                        redactedCount);

        return objectMapper.convertValue(brief, MAP_TYPE);
    }

    private static String normalizeFileId(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim().toUpperCase(Locale.ROOT);
        return s.isBlank() ? null : s;
    }

    private static String safeText(Object raw, String fallback, int maxChars) {
        if (raw == null) return fallback;
        String text = String.valueOf(raw).trim();
        if (text.isBlank()) return fallback;
        return text.length() <= maxChars ? text : text.substring(0, maxChars) + "...";
    }

    private static List<String> extractStringList(Object raw, int maxItems, int maxChars) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item == null) continue;
            String text = String.valueOf(item).trim();
            if (!text.isBlank()) {
                out.add(text.length() <= maxChars ? text : text.substring(0, maxChars) + "...");
            }
            if (out.size() >= maxItems) {
                break;
            }
        }
        return List.copyOf(out);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object raw) {
        return raw instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asMapList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                out.add((Map<String, Object>) m);
            }
        }
        return out;
    }

    private static String stringVal(Object raw, String fallback) {
        if (raw == null) return fallback;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? fallback : s;
    }
}
