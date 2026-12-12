package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import com.desktopautomation.orchestrator.capabilities.organizer.OrganizationPathSafety;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Deterministic Stage-1 selector for {@code ai-folder-organizer}: applies user {@code
 * ignorePatterns} and partial-download exclusions up front, selects inspectable files, size
 * collision hash candidates, and safe non-code/non-sensitive text extraction targets.
 */
@Component
public class SelectAiOrganizerTargetsHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.ai_organizer.select_targets@1";
    private static final int MAX_EXTRACT_FILES = 40;

    private static final Set<String> EXTRACTABLE_EXTENSIONS =
            Set.of(
                    ".pdf", ".docx", ".xlsx", ".pptx", ".txt", ".md", ".csv", ".rtf", ".html",
                    ".htm");

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Filter ignored files and select inspection, duplicate-hash, and safe text"
                            + " extraction targets.");

    private final SensitiveContentRedactor redactor;

    public SelectAiOrganizerTargetsHandler(SensitiveContentRedactor redactor) {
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
        boolean deduplicate = !Boolean.FALSE.equals(arguments.get("deduplicateByContent"));
        IgnorePatternMatcher ignoreMatcher =
                IgnorePatternMatcher.parse(stringVal(arguments.get("ignorePatterns"), ""));

        List<Map<String, Object>> entries =
                arguments.get("entries") instanceof List<?> list
                        ? (List<Map<String, Object>>) list
                        : List.of();

        List<Map<String, Object>> ignoredFiles = new ArrayList<>();
        List<Map<String, Object>> skippedDownloads = new ArrayList<>();
        List<Map<String, Object>> eligibleFiles = new ArrayList<>();
        List<String> inspectPaths = new ArrayList<>();
        Map<Long, List<String>> pathsBySize = new HashMap<>();

        for (Map<String, Object> entry : entries) {
            if (Boolean.TRUE.equals(entry.get("isDir"))) {
                continue;
            }
            String path = stringVal(entry.get("path"), "");
            String name = stringVal(entry.get("name"), "");
            if (path.isBlank()) {
                continue;
            }
            String relativePath = computeRelativePath(rootPath, path, name);

            if (Boolean.TRUE.equals(entry.get("isPartialDownload"))) {
                skippedDownloads.add(
                        Map.of(
                                "path",
                                path,
                                "fileName",
                                name,
                                "relativePath",
                                relativePath,
                                "reasonCode",
                                "ACTIVE_DOWNLOAD",
                                "reasonText",
                                "Skipped in-progress browser download."));
                continue;
            }

            Optional<String> matchedPattern = ignoreMatcher.match(name, relativePath);
            if (matchedPattern.isPresent()) {
                ignoredFiles.add(
                        Map.of(
                                "path",
                                path,
                                "fileName",
                                name,
                                "relativePath",
                                relativePath,
                                "matchedPattern",
                                matchedPattern.get(),
                                "reasonCode",
                                "IGNORED_BY_PATTERN",
                                "reasonText",
                                "Ignored by pattern '"
                                        + matchedPattern.get()
                                        + "' (excluded from AI and moves)."));
                continue;
            }

            eligibleFiles.add(entry);
            inspectPaths.add(path);
            long size = entry.get("sizeBytes") instanceof Number n ? n.longValue() : 0L;
            if (deduplicate && size > 0) {
                pathsBySize.computeIfAbsent(size, ignored -> new ArrayList<>()).add(path);
            }
        }

        List<String> hashCandidatePaths = new ArrayList<>();
        for (List<String> group : pathsBySize.values()) {
            if (group.size() >= 2) {
                hashCandidatePaths.addAll(group);
            }
        }

        // Only extract text from safe, non-code, non-sensitive document files (bounded to 40).
        List<String> extractPaths = new ArrayList<>();
        for (Map<String, Object> entry : eligibleFiles) {
            if (extractPaths.size() >= MAX_EXTRACT_FILES) {
                break;
            }
            String path = stringVal(entry.get("path"), "");
            String name = stringVal(entry.get("name"), "");
            String ext = OrganizationPathSafety.extractExtension(name.toLowerCase(Locale.ROOT));
            if (!EXTRACTABLE_EXTENSIONS.contains(ext)) {
                continue;
            }
            if (redactor.shouldSkipTextExtraction(name)) {
                continue;
            }
            extractPaths.add(path);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("inspectPaths", inspectPaths);
        result.put("hashCandidatePaths", hashCandidatePaths);
        result.put("extractPaths", extractPaths);
        result.put("hasExtractPaths", !extractPaths.isEmpty());
        result.put("ignoredFiles", ignoredFiles);
        result.put("skippedDownloads", skippedDownloads);
        result.put("eligibleFileCount", eligibleFiles.size());
        result.put("ignoredCount", ignoredFiles.size());
        return result;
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

    private static String stringVal(Object raw, String fallback) {
        return raw instanceof String s ? s : fallback;
    }
}
