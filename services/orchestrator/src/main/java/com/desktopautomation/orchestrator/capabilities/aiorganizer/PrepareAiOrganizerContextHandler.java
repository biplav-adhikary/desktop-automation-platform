package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.RedactionResult;
import com.desktopautomation.orchestrator.capabilities.organizer.DeterministicFileTagger;
import com.desktopautomation.orchestrator.capabilities.organizer.model.FileTag;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Deterministic Stage-2 context builder for {@code ai-folder-organizer}: runs {@link
 * DeterministicFileTagger}, exact SHA-256 duplicate resolution, and {@link
 * SensitiveContentRedactor}, then emits a prompt-injection-safe {@code <untrusted_file_catalog>}
 * keyed by opaque IDs ({@code F1..Fn}) alongside a local ground-truth {@code fileIndex}.
 */
@Component
public class PrepareAiOrganizerContextHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.ai_organizer.prepare@1";
    private static final int MAX_EXCERPT_CHARS_PER_FILE = 260;
    private static final int MAX_CATALOG_CHARS = 36_000;
    private static final Pattern DUPLICATE_NAME_HINT =
            Pattern.compile(".*(\\s\\(\\d+\\)|[-_ ]copy)$", Pattern.CASE_INSENSITIVE);

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Tag files deterministically, redact sensitive/code content into surrogates,"
                            + " and build a bounded catalog for AI folder design.");

    private final DeterministicFileTagger tagger;
    private final SensitiveContentRedactor redactor;

    public PrepareAiOrganizerContextHandler(
            DeterministicFileTagger tagger, SensitiveContentRedactor redactor) {
        this.tagger = tagger;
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
        String rootDir = stringVal(arguments.get("rootDirectory"), "");
        Path rootPath = rootDir.isBlank() ? null : Path.of(rootDir).toAbsolutePath().normalize();
        List<Map<String, Object>> entries = asMapList(arguments.get("entries"));
        List<Map<String, Object>> ignoredFiles = asMapList(arguments.get("ignoredFiles"));
        List<Map<String, Object>> skippedDownloads = asMapList(arguments.get("skippedDownloads"));
        List<Map<String, Object>> inspectItems = asMapList(arguments.get("inspectItems"));
        List<Map<String, Object>> extractedDocs = asMapList(arguments.get("extractedDocuments"));
        Map<String, Map<String, Object>> inspectByPath = indexByPath(inspectItems);
        Map<String, String> shaByPath = indexHashes(asMapList(arguments.get("hashes")));
        Map<String, String> extractedTextByPath = indexExtractedText(extractedDocs);
        Map<String, String> extractErrorByPath = indexExtractionErrors(extractedDocs);

        Set<String> excludedPaths = new HashSet<>();
        for (Map<String, Object> item : ignoredFiles) {
            excludedPaths.add(stringVal(item.get("path"), ""));
        }
        for (Map<String, Object> item : skippedDownloads) {
            excludedPaths.add(stringVal(item.get("path"), ""));
        }

        List<Map<String, Object>> skippedUnreadable = new ArrayList<>();
        List<Map<String, Object>> extractionWarnings = new ArrayList<>();
        List<Map<String, Object>> eligibleFiles = new ArrayList<>();
        List<String> existingPaths = new ArrayList<>();
        for (Map<String, Object> entry : entries) {
            if (Boolean.TRUE.equals(entry.get("isDir"))) {
                continue;
            }
            String path = stringVal(entry.get("path"), "");
            String name = stringVal(entry.get("name"), "");
            if (path.isBlank()) {
                continue;
            }
            existingPaths.add(path);
            if (excludedPaths.contains(path)) {
                continue;
            }
            Map<String, Object> inspect = inspectByPath.get(path);
            String inspectError = inspect == null ? "" : stringVal(inspect.get("error"), "").trim();
            if (!inspectError.isBlank()) {
                String compactReason = compactErrorReason(inspectError);
                String relativePath = computeRelativePath(rootPath, path, name);
                skippedUnreadable.add(
                        Map.of(
                                "path",
                                path,
                                "fileName",
                                name,
                                "relativePath",
                                relativePath,
                                "reasonCode",
                                "FILE_READ_ERROR",
                                "reasonText",
                                "Skipped due to file read error: " + compactReason));
                continue;
            }
            eligibleFiles.add(entry);
            String extractError = extractErrorByPath.getOrDefault(path, "");
            if (!extractError.isBlank()) {
                String compactReason = compactErrorReason(extractError);
                extractionWarnings.add(
                        Map.of(
                                "code",
                                "TEXT_EXTRACTION_SKIPPED",
                                "fileName",
                                name,
                                "path",
                                path,
                                "reason",
                                compactReason,
                                "message",
                                "Skipped deep text extraction for '"
                                        + name
                                        + "' ("
                                        + compactReason
                                        + "); organized using filename & metadata."));
            }
        }

        // Deterministic sort for reproducible F1..Fn IDs
        eligibleFiles.sort(Comparator.comparing(e -> stringVal(e.get("path"), "")));

        Map<String, String> duplicateToCanonical =
                determineCanonicalDuplicates(eligibleFiles, shaByPath);

        Map<String, Map<String, Object>> fileIndex = new LinkedHashMap<>();
        StringBuilder catalog = new StringBuilder();
        catalog.append("<untrusted_file_catalog>\n");

        int redactedCount = 0;
        int codeFileCount = 0;
        int sensitiveFileCount = 0;
        int ordinal = 0;

        for (Map<String, Object> entry : eligibleFiles) {
            ordinal++;
            String fileId = "F" + ordinal;
            String path = stringVal(entry.get("path"), "");
            String realName = stringVal(entry.get("name"), "");
            long sizeBytes = entry.get("sizeBytes") instanceof Number n ? n.longValue() : 0L;
            String relativePath = computeRelativePath(rootPath, path, realName);

            Map<String, Object> inspect = inspectByPath.getOrDefault(path, Map.of());
            String mimeType = stringVal(inspect.get("detectedMime"), "");
            String headerSnippet = stringVal(inspect.get("textSnippet"), "");
            String extractedSnippet = extractedTextByPath.getOrDefault(path, "");
            String combinedExcerpt = !extractedSnippet.isBlank() ? extractedSnippet : headerSnippet;

            String extWithDot =
                    com.desktopautomation.orchestrator.capabilities.organizer.OrganizationPathSafety
                            .extractExtension(realName.toLowerCase(Locale.ROOT));
            String extNoDot = extWithDot.startsWith(".") ? extWithDot.substring(1) : extWithDot;
            String duplicateOf = duplicateToCanonical.get(path);
            boolean isDup = duplicateOf != null;

            List<FileTag> extractedTags =
                    tagger.extractTags(realName, extNoDot, inspect, List.of());
            String baselineCategory = tagger.resolveCategory(extractedTags, isDup);
            String baselineConfidence =
                    tagger.assessConfidence(realName, extractedTags, isDup).name();
            String baselineReason =
                    extractedTags.isEmpty()
                            ? "Deterministic baseline (" + baselineCategory + ")"
                            : extractedTags.getFirst().detail();

            List<Map<String, Object>> tagMaps =
                    extractedTags.stream()
                            .map(t ->
                                    Map.<String, Object>of(
                                            "tag", t.tag(),
                                            "source", t.source(),
                                            "confidence", t.confidence(),
                                            "detail", t.detail()))
                            .toList();
            String tagSummary =
                    extractedTags.stream()
                            .map(FileTag::tag)
                            .distinct()
                            .limit(4)
                            .collect(Collectors.joining(", "));

            RedactionResult redaction =
                    redactor.redact(ordinal, realName, mimeType, combinedExcerpt);
            if (redaction.redacted()) {
                redactedCount++;
                if ("SOURCE_CODE".equals(redaction.category())) {
                    codeFileCount++;
                } else {
                    sensitiveFileCount++;
                }
            }

            String duplicateOfName =
                    duplicateOf == null ? null : Path.of(duplicateOf).getFileName().toString();

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("fileId", fileId);
            meta.put("path", path);
            meta.put("fileName", realName);
            meta.put("relativePath", relativePath);
            meta.put("sizeBytes", sizeBytes);
            meta.put("baselineCategory", baselineCategory);
            meta.put("baselineConfidence", baselineConfidence);
            meta.put("baselineReason", baselineReason);
            meta.put("tags", tagMaps);
            meta.put("duplicateOf", duplicateOf);
            meta.put("redacted", redaction.redacted());
            meta.put("redactionCategory", redaction.category());
            meta.put("redactionReason", redaction.reason());
            meta.put("surrogateFileName", redaction.surrogateFileName());
            fileIndex.put(fileId, meta);

            String excerptForAi = truncateExcerpt(redaction.safeExcerptForAi());
            StringBuilder line = new StringBuilder();
            line.append("- ")
                    .append(fileId)
                    .append(" | name: ")
                    .append(redaction.surrogateFileName())
                    .append(" | size: ")
                    .append(formatSize(sizeBytes))
                    .append(" | baseline: ")
                    .append(baselineCategory);
            if (!tagSummary.isBlank()) {
                line.append(" | tags: ").append(tagSummary);
            }
            if (redaction.redacted()) {
                line.append(" | privacy: ").append(redaction.category());
            }
            if (duplicateOf != null) {
                line.append(" | exactDuplicateOf: ")
                        .append(
                                redaction.redacted()
                                        ? "another_file"
                                        : (duplicateOfName == null
                                                ? "canonical"
                                                : duplicateOfName));
            }
            if (!excerptForAi.isBlank()) {
                line.append(" | excerpt: ").append(excerptForAi);
            }
            line.append('\n');

            if (catalog.length() + line.length() < MAX_CATALOG_CHARS) {
                catalog.append(line);
            }
        }
        catalog.append("</untrusted_file_catalog>");

        Map<String, Object> privacySummary = new LinkedHashMap<>();
        privacySummary.put("redactedForAiCount", redactedCount);
        privacySummary.put("codeFileCount", codeFileCount);
        privacySummary.put("sensitiveFileCount", sensitiveFileCount);
        privacySummary.put("ignoredCount", ignoredFiles.size());
        privacySummary.put("skippedDueToErrorsCount", skippedUnreadable.size());
        privacySummary.put("extractionSkippedCount", extractionWarnings.size());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rootDirectory", rootDir);
        result.put("catalogText", catalog.toString());
        result.put("fileIndex", fileIndex);
        result.put("existingPaths", existingPaths);
        result.put("ignoredFiles", ignoredFiles);
        result.put("skippedDownloads", skippedDownloads);
        result.put("skippedUnreadable", skippedUnreadable);
        result.put("extractionWarnings", extractionWarnings);
        result.put("privacySummary", privacySummary);
        result.put("totalEligibleFiles", eligibleFiles.size());
        return result;
    }

    private Map<String, String> determineCanonicalDuplicates(
            List<Map<String, Object>> files, Map<String, String> shaByPath) {
        Map<String, List<Map<String, Object>>> bySha = new HashMap<>();
        for (Map<String, Object> file : files) {
            String path = stringVal(file.get("path"), "");
            String sha = shaByPath.get(path);
            if (sha != null && !sha.isBlank()) {
                bySha.computeIfAbsent(sha, ignored -> new ArrayList<>()).add(file);
            }
        }
        Map<String, String> duplicateToCanonical = new HashMap<>();
        for (List<Map<String, Object>> group : bySha.values()) {
            if (group.size() < 2) {
                continue;
            }
            group.sort(
                    Comparator.comparing((Map<String, Object> e) ->
                                    DUPLICATE_NAME_HINT
                                            .matcher(stripExt(stringVal(e.get("name"), "")))
                                            .matches())
                            .thenComparingInt(e -> stringVal(e.get("name"), "").length())
                            .thenComparingLong(e ->
                                    e.get("modifiedAtMs") instanceof Number n
                                            ? n.longValue()
                                            : Long.MAX_VALUE)
                            .thenComparing(e -> stringVal(e.get("path"), "")));
            String canonicalPath = stringVal(group.getFirst().get("path"), "");
            for (int i = 1; i < group.size(); i++) {
                duplicateToCanonical.put(stringVal(group.get(i).get("path"), ""), canonicalPath);
            }
        }
        return duplicateToCanonical;
    }

    private static String truncateExcerpt(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String singleLine = text.replaceAll("\\s+", " ").trim();
        if (singleLine.length() <= MAX_EXCERPT_CHARS_PER_FILE) {
            return singleLine;
        }
        return singleLine.substring(0, MAX_EXCERPT_CHARS_PER_FILE) + "...";
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + "B";
        }
        if (bytes < 1024 * 1024) {
            return (bytes / 1024) + "KB";
        }
        return String.format(Locale.ROOT, "%.1fMB", bytes / (1024.0 * 1024.0));
    }

    private static String computeRelativePath(Path rootPath, String fullPath, String fallbackName) {
        if (rootPath == null) {
            return fallbackName;
        }
        try {
            Path p = Path.of(fullPath).toAbsolutePath().normalize();
            if (p.startsWith(rootPath)) {
                return rootPath.relativize(p).toString().replace('\\', '/');
            }
        } catch (IllegalArgumentException ignored) {
            // Fall back to filename
        }
        return fallbackName;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asMapList(Object raw) {
        return raw instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    private static Map<String, Map<String, Object>> indexByPath(List<Map<String, Object>> items) {
        Map<String, Map<String, Object>> map = new HashMap<>();
        for (Map<String, Object> item : items) {
            String path = stringVal(item.get("path"), "");
            if (!path.isBlank()) {
                map.put(path, item);
            }
        }
        return map;
    }

    private static Map<String, String> indexHashes(List<Map<String, Object>> items) {
        Map<String, String> map = new HashMap<>();
        for (Map<String, Object> item : items) {
            String path = stringVal(item.get("path"), "");
            String sha = stringVal(item.get("sha256"), "");
            if (!path.isBlank() && !sha.isBlank()) {
                map.put(path, sha);
            }
        }
        return map;
    }

    private static Map<String, String> indexExtractedText(List<Map<String, Object>> docs) {
        Map<String, String> map = new HashMap<>();
        for (Map<String, Object> doc : docs) {
            String path = stringVal(doc.get("path"), "");
            String text = stringVal(doc.get("text"), "");
            if (!path.isBlank() && !text.isBlank()) {
                map.put(path, text);
            }
        }
        return map;
    }

    private static Map<String, String> indexExtractionErrors(List<Map<String, Object>> docs) {
        Map<String, String> map = new HashMap<>();
        for (Map<String, Object> doc : docs) {
            String path = stringVal(doc.get("path"), "");
            String err = stringVal(doc.get("error"), "").trim();
            if (!path.isBlank() && !err.isBlank()) {
                map.put(path, err);
            }
        }
        return map;
    }

    private static String compactErrorReason(String raw) {
        String singleLine = raw.replaceAll("\\s+", " ").trim();
        if (singleLine.length() <= 140) {
            return singleLine;
        }
        return singleLine.substring(0, 137) + "...";
    }

    private static String stripExt(String name) {
        int idx = name.lastIndexOf('.');
        return idx > 0 ? name.substring(0, idx) : name;
    }

    private static String stringVal(Object raw, String fallback) {
        return raw instanceof String s ? s : fallback;
    }
}
