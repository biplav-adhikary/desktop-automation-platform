package com.desktopautomation.orchestrator.capabilities.finder;

import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Deterministically selects bounded extractable file paths from a scanned folder according to the
 * user's file scope and natural-language query tokens before invoking local text/OCR extraction.
 */
@Component
public class SelectExtractTargetsHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.document_finder.select_targets@1";
    private static final int MAX_EXTRACT_FILES = 80;
    private static final long MAX_EXTRACTABLE_BYTES = 15L * 1024L * 1024L;

    private static final Set<String> DOCUMENT_EXTENSIONS =
            Set.of(
                    "pdf",
                    "docx",
                    "xlsx",
                    "pptx",
                    "txt",
                    "md",
                    "markdown",
                    "csv",
                    "tsv",
                    "json",
                    "yaml",
                    "yml",
                    "xml",
                    "html",
                    "htm",
                    "log",
                    "rtf");
    private static final Set<String> IMAGE_EXTENSIONS =
            Set.of("png", "jpg", "jpeg", "webp", "heic", "tif", "tiff");

    @Override
    public CapabilityDescriptor descriptor() {
        return new CapabilityDescriptor(
                CAPABILITY_ID,
                ExecutionStrategy.HEADLESS,
                false,
                EffectClass.READ,
                "Deterministically filter scanned files to bounded document and screenshot"
                        + " extraction targets.");
    }

    @Override
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        List<Map<String, Object>> entries = castMapList(arguments.get("entries"));
        String fileScope =
                arguments.get("fileScope") == null
                        ? "ALL_SUPPORTED"
                        : String.valueOf(arguments.get("fileScope"))
                                .trim()
                                .toUpperCase(Locale.ROOT);
        String query = arguments.get("query") == null ? "" : String.valueOf(arguments.get("query"));
        List<String> queryTokens = tokenize(query);

        boolean includeDocs = !"IMAGES_AND_SCREENSHOTS".equals(fileScope);
        boolean includeImages = !"DOCUMENTS_ONLY".equals(fileScope);

        record ScoredEntry(String path, int filenameScore, long modifiedMs) {}
        List<ScoredEntry> eligible = new ArrayList<>();
        int skippedUnsupported = 0;

        for (Map<String, Object> entry : entries) {
            if (Boolean.TRUE.equals(entry.get("isDir"))
                    || Boolean.TRUE.equals(entry.get("isPartialDownload"))) {
                continue;
            }
            String path = asString(entry.get("path"));
            if (path == null || path.isBlank()) {
                continue;
            }
            long sizeBytes = asLong(entry.get("sizeBytes"));
            if (sizeBytes <= 0 || sizeBytes > MAX_EXTRACTABLE_BYTES) {
                skippedUnsupported++;
                continue;
            }

            String ext = asString(entry.get("extension"));
            String extLower = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
            boolean isDoc = DOCUMENT_EXTENSIONS.contains(extLower);
            boolean isImg = IMAGE_EXTENSIONS.contains(extLower);

            if ((isDoc && includeDocs) || (isImg && includeImages)) {
                String nameLower =
                        (asString(entry.get("relativePath")) + " " + asString(entry.get("name")))
                                .toLowerCase(Locale.ROOT);
                int score = 0;
                for (String token : queryTokens) {
                    if (nameLower.contains(token)) {
                        score += 10;
                    }
                }
                eligible.add(new ScoredEntry(path, score, asLong(entry.get("modifiedEpochMs"))));
            } else {
                skippedUnsupported++;
            }
        }

        eligible.sort(
                Comparator.comparingInt(ScoredEntry::filenameScore)
                        .reversed()
                        .thenComparing(
                                Comparator.comparingLong(ScoredEntry::modifiedMs).reversed()));

        List<String> extractPaths =
                eligible.stream().limit(MAX_EXTRACT_FILES).map(ScoredEntry::path).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("extractPaths", extractPaths);
        result.put("eligibleCount", eligible.size());
        result.put("selectedCount", extractPaths.size());
        result.put("skippedUnsupportedCount", skippedUnsupported);
        result.put("hasCandidates", !extractPaths.isEmpty());
        result.put("enableOcr", includeImages);
        return result;
    }

    static List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String[] parts = text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        List<String> tokens = new ArrayList<>();
        for (String p : parts) {
            if (p.length() >= 3) {
                tokens.add(p);
            }
        }
        return tokens;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> castMapList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                result.add((Map<String, Object>) map);
            }
        }
        return result;
    }

    static String asString(Object val) {
        return val == null ? null : String.valueOf(val);
    }

    static long asLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }
}
