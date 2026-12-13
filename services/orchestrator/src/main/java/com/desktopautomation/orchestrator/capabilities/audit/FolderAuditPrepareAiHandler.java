package com.desktopautomation.orchestrator.capabilities.audit;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.SensitiveContentRedactor;
import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.RedactionResult;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Builds a bounded, privacy-redacted audit digest for optional AI Executive Insights (Spec 0006).
 *
 * <p>Reuses {@link SensitiveContentRedactor} so credentials, private keys, government IDs, custom
 * private-keyword files, and source code NEVER send raw filenames or snippets to cloud LLMs — only
 * anonymized surrogate descriptors keyed to {@code F1..Fn}.
 */
@Component
public class FolderAuditPrepareAiHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.folder_audit.prepare_ai@1";

    private static final int MAX_REPRESENTATIVE_FILES = 60;
    private static final int MAX_SNIPPET_CHARS = 180;

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Build a privacy-redacted workspace digest and fileId manifest for optional AI"
                            + " audit synthesis.");

    private final SensitiveContentRedactor redactor;

    public FolderAuditPrepareAiHandler(SensitiveContentRedactor redactor) {
        this.redactor = redactor;
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        Map<String, Object> report =
                arguments.get("report") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        List<Map<String, Object>> inspectItems = asMapList(arguments.get("inspectItems"));
        List<String> privateKeywords = parsePrivateKeywords(arguments.get("privateKeywords"));

        Map<String, Map<String, Object>> inspectByPath = new HashMap<>();
        for (Map<String, Object> item : inspectItems) {
            String path = stringVal(item.get("path"), "");
            if (!path.isBlank()) {
                inspectByPath.put(path, item);
            }
        }

        Map<String, Map<String, Object>> fileIndex = new LinkedHashMap<>();
        Map<String, String> pathToFileId = new HashMap<>();
        int redactedCount = 0;

        List<Map<String, Object>> reportFiles = asMapList(report.get("files"));
        List<Map<String, Object>> sprawlGroups = asMapList(report.get("versionSprawlGroups"));

        // First register every file appearing in version-sprawl groups so AI advice can cite them.
        List<Map<String, Object>> prioritizedFiles = new ArrayList<>();
        Map<String, Map<String, Object>> reportFilesByPath = new HashMap<>();
        for (Map<String, Object> rf : reportFiles) {
            String p = stringVal(rf.get("path"), "");
            if (!p.isBlank()) {
                reportFilesByPath.put(p, rf);
            }
        }
        for (Map<String, Object> group : sprawlGroups) {
            for (Map<String, Object> sf : asMapList(group.get("files"))) {
                String p = stringVal(sf.get("path"), "");
                if (!p.isBlank() && !pathToFileId.containsKey(p)) {
                    Map<String, Object> rich = reportFilesByPath.getOrDefault(p, sf);
                    prioritizedFiles.add(rich);
                    pathToFileId.put(p, ""); // placeholder for dedup
                }
            }
        }
        for (Map<String, Object> rf : reportFiles) {
            if (prioritizedFiles.size() >= MAX_REPRESENTATIVE_FILES) {
                break;
            }
            String p = stringVal(rf.get("path"), "");
            if (!p.isBlank() && !pathToFileId.containsKey(p)) {
                prioritizedFiles.add(rf);
                pathToFileId.put(p, "");
            }
        }
        pathToFileId.clear();

        StringBuilder digest = new StringBuilder();
        digest.append("<untrusted_workspace_metadata>\n");

        Map<String, Object> summary = asMap(report.get("summary"));
        Map<String, Object> health = asMap(report.get("health"));
        digest.append("SUMMARY:\n");
        digest.append("- Regular files: ")
                .append(summary.getOrDefault("regularFiles", 0))
                .append('\n');
        digest.append("- Subfolders: ").append(summary.getOrDefault("subfolders", 0)).append('\n');
        digest.append("- Total bytes: ")
                .append(
                        FolderAuditAnalyzeHandler.formatBytesHuman(
                                asLong(summary.get("totalBytes"))))
                .append('\n');
        digest.append("- Reclaimable bytes: ")
                .append(
                        FolderAuditAnalyzeHandler.formatBytesHuman(
                                asLong(summary.get("reclaimableBytes"))))
                .append('\n');
        digest.append("- Deterministic health score: ")
                .append(health.getOrDefault("score", 0))
                .append("/100 (")
                .append(health.getOrDefault("grade", "UNKNOWN"))
                .append(")\n");
        digest.append("- Duplicate files: ")
                .append(summary.getOrDefault("duplicateFilesCount", 0))
                .append('\n');
        digest.append("- Stale files: ")
                .append(summary.getOrDefault("staleFilesCount", 0))
                .append('\n');

        List<Map<String, Object>> categories = asMapList(report.get("categoryBreakdown"));
        if (!categories.isEmpty()) {
            digest.append("\nCATEGORIES:\n");
            for (Map<String, Object> c : categories) {
                digest.append("- ")
                        .append(stringVal(c.get("category"), "Other"))
                        .append(": ")
                        .append(c.getOrDefault("fileCount", 0))
                        .append(" files (")
                        .append(
                                FolderAuditAnalyzeHandler.formatBytesHuman(
                                        asLong(c.get("totalBytes"))))
                        .append(", ")
                        .append(c.getOrDefault("percentOfBytes", 0))
                        .append("%)\n");
            }
        }

        List<Map<String, Object>> findings = asMapList(report.get("findings"));
        if (!findings.isEmpty()) {
            digest.append("\nDETERMINISTIC FINDINGS:\n");
            for (Map<String, Object> f : findings) {
                digest.append("- [")
                        .append(stringVal(f.get("severity"), "INFO"))
                        .append("] ")
                        .append(stringVal(f.get("code"), "FINDING"))
                        .append(": ")
                        .append(stringVal(f.get("title"), ""))
                        .append('\n');
            }
        }

        digest.append("\nREPRESENTATIVE FILES (use ONLY these fileIds in versionSprawlAdvice):\n");
        int ordinal = 0;
        for (Map<String, Object> f : prioritizedFiles) {
            ordinal++;
            String fileId = "F" + ordinal;
            String path = stringVal(f.get("path"), "");
            String name = stringVal(f.get("name"), "file_" + ordinal);
            String category = stringVal(f.get("category"), "Other");
            long sizeBytes = asLong(f.get("sizeBytes"));
            long ageDays = asLong(f.get("ageDays"));

            Map<String, Object> inspect = inspectByPath.get(path);
            String rawSnippet =
                    inspect != null && inspect.get("textSnippet") instanceof String s ? s : "";

            boolean matchesPrivateKw = matchesPrivateKeyword(name, rawSnippet, privateKeywords);
            boolean isSensitiveCategory =
                    "Private".equalsIgnoreCase(category)
                            || "Govt & Official".equalsIgnoreCase(category);

            RedactionResult shield = redactor.redact(ordinal, name, null, rawSnippet);
            boolean withholdContent = shield.redacted() || matchesPrivateKw || isSensitiveCategory;
            if (withholdContent) {
                redactedCount++;
            }

            String displayName =
                    shield.redacted()
                            ? shield.surrogateFileName()
                            : (matchesPrivateKw || isSensitiveCategory
                                    ? "private_sensitive_file_" + ordinal
                                    : shield.surrogateFileName());
            String safeExcerpt =
                    withholdContent
                            ? "[Sensitive or code content withheld locally]"
                            : truncate(shield.safeExcerptForAi(), MAX_SNIPPET_CHARS);

            pathToFileId.put(path, fileId);
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("fileId", fileId);
            canonical.put("path", path);
            canonical.put("name", name);
            canonical.put("category", category);
            canonical.put("sizeBytes", sizeBytes);
            canonical.put("ageDays", ageDays);
            canonical.put("redacted", withholdContent);
            fileIndex.put(fileId, canonical);

            digest.append("- ")
                    .append(fileId)
                    .append(" | name: ")
                    .append(displayName)
                    .append(" | category: ")
                    .append(category)
                    .append(" | size: ")
                    .append(FolderAuditAnalyzeHandler.formatBytesHuman(sizeBytes))
                    .append(" | ageDays: ")
                    .append(ageDays);
            if (!safeExcerpt.isBlank()) {
                digest.append(" | excerpt: ").append(safeExcerpt.replace('\n', ' '));
            }
            digest.append('\n');
        }

        if (!sprawlGroups.isEmpty()) {
            digest.append("\nVERSION SPRAWL CANDIDATE GROUPS:\n");
            for (Map<String, Object> group : sprawlGroups) {
                String stem = stringVal(group.get("baseStem"), "group");
                List<String> ids = new ArrayList<>();
                for (Map<String, Object> sf : asMapList(group.get("files"))) {
                    String fid = pathToFileId.get(stringVal(sf.get("path"), ""));
                    if (fid != null) {
                        ids.add(fid);
                    }
                }
                if (ids.size() >= 2) {
                    digest.append("- stem='")
                            .append(stem)
                            .append("' fileIds=")
                            .append(ids)
                            .append('\n');
                }
            }
        }

        digest.append("</untrusted_workspace_metadata>");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("digestText", digest.toString());
        result.put("fileIndex", fileIndex);
        result.put("representativeFileCount", fileIndex.size());
        result.put("redactedFilesCount", redactedCount);
        return result;
    }

    private static boolean matchesPrivateKeyword(
            String fileName, String snippet, List<String> keywords) {
        if (keywords.isEmpty()) {
            return false;
        }
        String hayName = fileName.toLowerCase(Locale.ROOT);
        String haySnippet = snippet.toLowerCase(Locale.ROOT);
        for (String kw : keywords) {
            String lower = kw.toLowerCase(Locale.ROOT);
            if (hayName.contains(lower) || haySnippet.contains(lower)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> parsePrivateKeywords(Object raw) {
        if (!(raw instanceof String s) || s.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String token : s.split(",")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static String truncate(String text, int max) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String cleaned = text.trim();
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max) + "...";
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

    private static long asLong(Object raw) {
        return raw instanceof Number n ? n.longValue() : 0L;
    }
}
