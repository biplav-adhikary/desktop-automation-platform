package com.desktopautomation.orchestrator.capabilities.organizer;

import com.desktopautomation.orchestrator.capabilities.organizer.model.ConfidenceLevel;
import com.desktopautomation.orchestrator.capabilities.organizer.model.FileTag;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationAction;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationPlan;
import com.desktopautomation.orchestrator.capabilities.organizer.model.PlannedFileOperation;
import com.desktopautomation.orchestrator.capabilities.organizer.model.ProposedFolderNode;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Pure deterministic Stage-2 planner producing the reusable {@link OrganizationPlan} contract from
 * scanned entries, inspected provenance/headers, and exact SHA-256 hashes.
 */
@Component
public class WorkspaceOrganizerPlanHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.workspace_organizer.plan@1";

    private static final Pattern DUPLICATE_NAME_HINT =
            Pattern.compile(".*(\\s\\(\\d+\\)|[-_ ]copy)$", Pattern.CASE_INSENSITIVE);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Generate a deterministic, previewable OrganizationPlan from file signals.");

    private final DeterministicFileTagger tagger;
    private final ObjectMapper objectMapper;

    public WorkspaceOrganizerPlanHandler(
            DeterministicFileTagger tagger, ObjectMapper objectMapper) {
        this.tagger = tagger;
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
        String rootDir = stringVal(arguments.get("rootDirectory"), "");
        if (rootDir.isBlank()) {
            throw new IllegalArgumentException(
                    "rootDirectory is required to build an OrganizationPlan.");
        }

        String defaultLowAction =
                stringVal(arguments.get("defaultLowConfidenceAction"), "LEAVE_IN_PLACE");
        List<String> privateKeywords = parsePrivateKeywords(arguments.get("privateKeywords"));

        List<Map<String, Object>> entries = asMapList(arguments.get("entries"));
        Map<String, Map<String, Object>> inspectByPath =
                indexByPath(asMapList(arguments.get("inspectItems")));
        Map<String, String> shaByPath = indexHashes(asMapList(arguments.get("hashes")));

        // Track existing paths inside root so planned destinations never collide with existing
        // files.
        Set<String> occupiedDestinations = new HashSet<>();
        List<Map<String, Object>> files = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();

        for (Map<String, Object> entry : entries) {
            String path = stringVal(entry.get("path"), "");
            String name = stringVal(entry.get("name"), "");
            if (path.isBlank()) {
                continue;
            }
            if (!Boolean.TRUE.equals(entry.get("isDir"))) {
                occupiedDestinations.add(path);
            }
            if (Boolean.TRUE.equals(entry.get("isDir"))) {
                continue;
            }
            if (Boolean.TRUE.equals(entry.get("isPartialDownload"))) {
                skipped.add(
                        Map.of(
                                "path",
                                path,
                                "fileName",
                                name,
                                "reasonCode",
                                "ACTIVE_DOWNLOAD",
                                "reasonText",
                                "Skipped in-progress browser download."));
                continue;
            }
            files.add(entry);
        }

        // Determine exact-content duplicate winners deterministically
        Map<String, String> duplicateToCanonical = determineCanonicalDuplicates(files, shaByPath);

        List<PlannedFileOperation> operations = new ArrayList<>();
        List<PlannedFileOperation> lowConfidenceItems = new ArrayList<>();
        List<Map<String, Object>> warnings = new ArrayList<>();
        Set<String> directoriesToCreate = new LinkedHashSet<>();

        long reclaimableDuplicateBytes = 0L;
        int opCounter = 0;

        for (Map<String, Object> file : files) {
            String sourcePath = stringVal(file.get("path"), "");
            String fileName = stringVal(file.get("name"), "");
            String extension =
                    file.get("extension") instanceof String ext
                            ? ext.toLowerCase(Locale.ROOT)
                            : null;
            long sizeBytes = asLong(file.get("sizeBytes"));

            Map<String, Object> inspect = inspectByPath.get(sourcePath);
            List<FileTag> tags =
                    new ArrayList<>(
                            tagger.extractTags(fileName, extension, inspect, privateKeywords));

            String canonicalOf = duplicateToCanonical.get(sourcePath);
            boolean isDuplicate = canonicalOf != null;
            if (isDuplicate) {
                tags.add(
                        new FileTag(
                                "dup:exact",
                                "SHA256",
                                1.0,
                                "Exact byte-for-byte duplicate of '"
                                        + Path.of(canonicalOf).getFileName()
                                        + "'."));
                reclaimableDuplicateBytes += sizeBytes;
            }

            if (inspect != null && Boolean.TRUE.equals(inspect.get("extensionMismatch"))) {
                warnings.add(
                        Map.of(
                                "path",
                                sourcePath,
                                "code",
                                "EXTENSION_MISMATCH",
                                "message",
                                "File extension does not match detected content signature ("
                                        + stringVal(inspect.get("detectedMime"), "unknown")
                                        + ")."));
            }

            ConfidenceLevel confidence = tagger.assessConfidence(fileName, tags, isDuplicate);
            String category = tagger.resolveCategory(tags, isDuplicate);
            String reason =
                    buildReasonSummary(tags, confidence, category, isDuplicate, canonicalOf);

            OrganizationAction action;
            String destinationPath;

            if (isDuplicate) {
                action = OrganizationAction.QUARANTINE_DUPLICATE;
                destinationPath =
                        resolveUniqueDestination(
                                Path.of(rootDir, "_Duplicates", fileName), occupiedDestinations);
                directoriesToCreate.add(Path.of(rootDir, "_Duplicates").toString());
            } else if (confidence == ConfidenceLevel.LOW) {
                switch (defaultLowAction) {
                    case "MOVE_TO_NEEDS_REVIEW" -> {
                        category = "_Needs Review";
                        action = OrganizationAction.MOVE;
                        destinationPath =
                                resolveUniqueDestination(
                                        Path.of(rootDir, category, fileName), occupiedDestinations);
                        directoriesToCreate.add(Path.of(rootDir, category).toString());
                    }
                    case "FALLBACK_BY_TYPE" -> {
                        action = OrganizationAction.MOVE;
                        destinationPath =
                                resolveUniqueDestination(
                                        Path.of(rootDir, category, fileName), occupiedDestinations);
                        directoriesToCreate.add(Path.of(rootDir, category).toString());
                    }
                    default -> {
                        // LEAVE_IN_PLACE (zero-friction safe default)
                        action = OrganizationAction.SKIP;
                        destinationPath = sourcePath;
                    }
                }
            } else {
                action = OrganizationAction.MOVE;
                Path targetFolder = Path.of(rootDir, category);
                Path candidateDest = targetFolder.resolve(fileName);
                if (candidateDest.toString().equals(sourcePath)) {
                    action = OrganizationAction.SKIP;
                    destinationPath = sourcePath;
                } else {
                    destinationPath = resolveUniqueDestination(candidateDest, occupiedDestinations);
                    directoriesToCreate.add(targetFolder.toString());
                }
            }

            if (action != OrganizationAction.SKIP) {
                occupiedDestinations.add(destinationPath);
            }

            opCounter++;
            PlannedFileOperation op =
                    new PlannedFileOperation(
                            "op_" + String.format("%04d", opCounter),
                            sourcePath,
                            fileName,
                            destinationPath,
                            category,
                            action,
                            confidence,
                            tags,
                            canonicalOf,
                            sizeBytes,
                            reason);
            operations.add(op);
            if (confidence == ConfidenceLevel.LOW) {
                lowConfidenceItems.add(op);
            }
        }

        List<ProposedFolderNode> proposedTree = buildProposedTree(rootDir, operations);
        long plannedMoves =
                operations.stream().filter(o -> o.action() != OrganizationAction.SKIP).count();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalScanned", entries.size());
        summary.put("regularFilesAnalyzed", files.size());
        summary.put("plannedMoves", plannedMoves);
        summary.put("plannedMkdirs", directoriesToCreate.size());
        summary.put("duplicatesDetected", duplicateToCanonical.size());
        summary.put("reclaimableDuplicateBytes", reclaimableDuplicateBytes);
        summary.put("lowConfidenceCount", lowConfidenceItems.size());
        summary.put("skippedActiveDownloads", skipped.size());
        summary.put("warningsCount", warnings.size());

        OrganizationPlan plan =
                new OrganizationPlan(
                        "plan_" + UUID.randomUUID().toString().replace("-", ""),
                        rootDir,
                        defaultLowAction,
                        summary,
                        List.copyOf(directoriesToCreate),
                        operations,
                        lowConfidenceItems,
                        proposedTree,
                        skipped,
                        warnings);

        return objectMapper.convertValue(plan, MAP_TYPE);
    }

    private static Map<String, String> determineCanonicalDuplicates(
            List<Map<String, Object>> files, Map<String, String> shaByPath) {
        Map<String, List<Map<String, Object>>> byHash = new LinkedHashMap<>();
        for (Map<String, Object> file : files) {
            String path = stringVal(file.get("path"), "");
            String sha = shaByPath.get(path);
            if (sha != null && !sha.isBlank()) {
                byHash.computeIfAbsent(sha, ignored -> new ArrayList<>()).add(file);
            }
        }

        Map<String, String> duplicateToCanonical = new HashMap<>();
        for (List<Map<String, Object>> group : byHash.values()) {
            if (group.size() < 2) {
                continue;
            }
            // Pick cleanest name (no "(1)" / "copy" suffix), then oldest mtime, then shortest name.
            group.sort(
                    Comparator.comparing((Map<String, Object> f) ->
                                    DUPLICATE_NAME_HINT
                                            .matcher(stripExt(stringVal(f.get("name"), "")))
                                            .matches())
                            .thenComparingLong(f -> asLongOrMax(f.get("modifiedEpochMs")))
                            .thenComparingInt(f -> stringVal(f.get("name"), "").length())
                            .thenComparing(f -> stringVal(f.get("path"), "")));

            String canonicalPath = stringVal(group.getFirst().get("path"), "");
            for (int i = 1; i < group.size(); i++) {
                duplicateToCanonical.put(stringVal(group.get(i).get("path"), ""), canonicalPath);
            }
        }
        return duplicateToCanonical;
    }

    private static List<ProposedFolderNode> buildProposedTree(
            String rootDir, List<PlannedFileOperation> operations) {
        Map<String, List<PlannedFileOperation>> grouped = new LinkedHashMap<>();
        for (PlannedFileOperation op : operations) {
            if (op.action() == OrganizationAction.SKIP) {
                continue;
            }
            grouped.computeIfAbsent(op.assignedCategory(), ignored -> new ArrayList<>()).add(op);
        }

        List<ProposedFolderNode> nodes = new ArrayList<>();
        for (Map.Entry<String, List<PlannedFileOperation>> entry : grouped.entrySet()) {
            String category = entry.getKey();
            List<PlannedFileOperation> items = entry.getValue();
            long bytes = items.stream().mapToLong(PlannedFileOperation::sizeBytes).sum();
            List<String> opIds = items.stream().map(PlannedFileOperation::opId).toList();
            nodes.add(
                    new ProposedFolderNode(
                            category,
                            Path.of(rootDir, category).toString(),
                            items.size(),
                            bytes,
                            opIds));
        }
        return nodes;
    }

    private static String buildReasonSummary(
            List<FileTag> tags,
            ConfidenceLevel confidence,
            String category,
            boolean isDuplicate,
            String canonicalOf) {
        if (isDuplicate && canonicalOf != null) {
            return "Exact SHA-256 duplicate of '" + Path.of(canonicalOf).getFileName() + "'.";
        }
        FileTag primary =
                tags.stream()
                        .filter(t -> !t.tag().startsWith("type:") && !t.tag().startsWith("warn:"))
                        .max(Comparator.comparingDouble(FileTag::confidence))
                        .orElse(null);
        if (primary != null) {
            return primary.detail();
        }
        if (confidence == ConfidenceLevel.LOW) {
            return "Generic or ambiguous signals — available for optional review.";
        }
        return "Classified by file format into '" + category + "'.";
    }

    public static String resolveUniqueDestination(Path candidate, Set<String> occupied) {
        String raw = candidate.toString();
        if (!occupied.contains(raw)) {
            return raw;
        }
        Path parent = candidate.getParent();
        String fileName = candidate.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";

        for (int n = 2; n < 10_000; n++) {
            Path alt = parent.resolve(stem + "-" + n + ext);
            if (!occupied.contains(alt.toString())) {
                return alt.toString();
            }
        }
        return parent.resolve(stem + "-" + UUID.randomUUID().toString().substring(0, 8) + ext)
                .toString();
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

    private static List<String> parsePrivateKeywords(Object raw) {
        if (!(raw instanceof String s) || s.isBlank()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (String part : s.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private static String stripExt(String name) {
        int idx = name.lastIndexOf('.');
        return idx > 0 ? name.substring(0, idx) : name;
    }

    private static String stringVal(Object val, String fallback) {
        return val instanceof String s ? s : fallback;
    }

    private static long asLong(Object val) {
        return val instanceof Number n ? n.longValue() : 0L;
    }

    private static long asLongOrMax(Object val) {
        return val instanceof Number n ? n.longValue() : Long.MAX_VALUE;
    }
}
