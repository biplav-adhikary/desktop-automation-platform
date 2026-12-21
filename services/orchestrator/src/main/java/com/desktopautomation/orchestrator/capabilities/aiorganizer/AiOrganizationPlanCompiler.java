package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.PlanDiffSummary;
import com.desktopautomation.orchestrator.capabilities.organizer.OrganizationPathSafety;
import com.desktopautomation.orchestrator.capabilities.organizer.model.ConfidenceLevel;
import com.desktopautomation.orchestrator.capabilities.organizer.model.FileTag;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationAction;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationPlan;
import com.desktopautomation.orchestrator.capabilities.organizer.model.PlannedFileOperation;
import com.desktopautomation.orchestrator.capabilities.organizer.model.ProposedFolderNode;
import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Deterministic compiler translating a validated LLM folder proposal ({@code F1..Fn} -> logical
 * folder paths) back into real local paths inside the reusable {@link OrganizationPlan} contract.
 *
 * <p>Guarantees:
 *
 * <ul>
 *   <li>Zero hallucinated file IDs or out-of-scope paths can enter the plan.
 *   <li>100% of non-ignored scanned files are accounted for (fallback to deterministic tags).
 *   <li>Redacted code/sensitive files are mapped back to their real filenames and never AI-renamed.
 *   <li>Duplicate destination filenames resolve cleanly with {@code " 2"}, {@code " 3"} postfixes.
 * </ul>
 */
@Component
public class AiOrganizationPlanCompiler {

    public record CompilationResult(
            OrganizationPlan plan,
            String assistantMessage,
            List<String> suggestions,
            PlanDiffSummary diff) {}

    @SuppressWarnings("unchecked")
    public CompilationResult compile(
            String rootDirectory,
            Map<String, Map<String, Object>> fileIndex,
            List<String> existingPaths,
            List<Map<String, Object>> ignoredFiles,
            List<Map<String, Object>> skippedDownloads,
            Map<String, Object> privacySummary,
            Map<String, Object> llmStructuredOutput,
            int maxFolderDepth,
            boolean allowAiRenaming,
            boolean deduplicateByContent,
            OrganizationPlan previousPlan) {
        return compile(
                rootDirectory,
                fileIndex,
                existingPaths,
                ignoredFiles,
                skippedDownloads,
                List.of(),
                List.of(),
                privacySummary,
                llmStructuredOutput,
                maxFolderDepth,
                allowAiRenaming,
                deduplicateByContent,
                previousPlan);
    }

    @SuppressWarnings("unchecked")
    public CompilationResult compile(
            String rootDirectory,
            Map<String, Map<String, Object>> fileIndex,
            List<String> existingPaths,
            List<Map<String, Object>> ignoredFiles,
            List<Map<String, Object>> skippedDownloads,
            List<Map<String, Object>> skippedUnreadable,
            List<Map<String, Object>> extractionWarnings,
            Map<String, Object> privacySummary,
            Map<String, Object> llmStructuredOutput,
            int maxFolderDepth,
            boolean allowAiRenaming,
            boolean deduplicateByContent,
            OrganizationPlan previousPlan) {
        if (rootDirectory == null || rootDirectory.isBlank()) {
            throw new IllegalArgumentException(
                    "rootDirectory is required to compile an OrganizationPlan.");
        }
        Path rootPath = Path.of(rootDirectory).toAbsolutePath().normalize();
        Map<String, Object> safeLlm = llmStructuredOutput == null ? Map.of() : llmStructuredOutput;

        // 1. Parse folder descriptions suggested by AI
        Map<String, String> folderDescriptions = new LinkedHashMap<>();
        if (safeLlm.get("folders") instanceof List<?> foldersList) {
            for (Object rawFolder : foldersList) {
                if (rawFolder instanceof Map<?, ?> fm) {
                    String rawPath = stringVal(fm.get("path"), "");
                    String desc = stringVal(fm.get("description"), "");
                    if (!rawPath.isBlank()) {
                        try {
                            String clean =
                                    OrganizationPathSafety.sanitizeRelativeFolderPath(
                                            rawPath, maxFolderDepth);
                            folderDescriptions.putIfAbsent(clean, desc);
                        } catch (CapabilityPolicyValidator.PolicyViolationException ignored) {
                            // Ignore unsafe folder names suggested by LLM
                        }
                    }
                }
            }
        }

        // 2. Index valid LLM assignments by fileId (discard hallucinated IDs)
        Map<String, Map<String, Object>> assignmentByFileId = new HashMap<>();
        int hallucinatedDropped = 0;
        if (safeLlm.get("assignments") instanceof List<?> assignList) {
            for (Object rawAssign : assignList) {
                if (rawAssign instanceof Map<?, ?> am) {
                    String fid = stringVal(am.get("fileId"), "").trim();
                    if (fileIndex.containsKey(fid)) {
                        assignmentByFileId.putIfAbsent(fid, (Map<String, Object>) am);
                    } else if (!fid.isBlank()) {
                        hallucinatedDropped++;
                    }
                }
            }
        }

        // 3. Track occupied destination paths (case-insensitive) for collision-free " {number}"
        // naming. Exclude source paths of files we are about to move only if not re-targeted,
        // while keeping ignored/skipped files firmly reserved so nothing overwrites them.
        Set<String> occupiedLower = new HashSet<>();
        for (String existing : existingPaths) {
            if (existing != null && !existing.isBlank()) {
                occupiedLower.add(existing.toLowerCase(Locale.ROOT));
            }
        }

        List<PlannedFileOperation> operations = new ArrayList<>();
        List<PlannedFileOperation> lowConfidenceItems = new ArrayList<>();
        Map<String, List<PlannedFileOperation>> opsByFolder = new LinkedHashMap<>();
        Set<String> directoriesToCreate = new LinkedHashSet<>();
        List<Map<String, Object>> warnings = new ArrayList<>();
        if (extractionWarnings != null) {
            warnings.addAll(extractionWarnings);
        }

        int filesToMove = 0;
        int duplicateCount = 0;
        long duplicateBytesReclaimable = 0L;
        int renamedCount = 0;
        int fallbackCount = 0;

        int opCounter = 0;
        for (Map.Entry<String, Map<String, Object>> entry : fileIndex.entrySet()) {
            opCounter++;
            String fileId = entry.getKey();
            Map<String, Object> meta = entry.getValue();

            String opId = "op_" + opCounter;
            String sourcePath = stringVal(meta.get("path"), "");
            String realFileName = stringVal(meta.get("fileName"), "");
            long sizeBytes = meta.get("sizeBytes") instanceof Number n ? n.longValue() : 0L;
            String duplicateOf =
                    meta.get("duplicateOf") instanceof String s && !s.isBlank() ? s : null;
            boolean redacted = Boolean.TRUE.equals(meta.get("redacted"));
            String baselineCategory = stringVal(meta.get("baselineCategory"), "Misc");
            String baselineReason = stringVal(meta.get("baselineReason"), "Deterministic baseline");
            List<FileTag> tags = parseTags(meta.get("tags"));

            Map<String, Object> llmAssign = assignmentByFileId.get(fileId);

            // Exact SHA-256 duplicates default to _Duplicates unless user/AI explicitly requested
            // LEAVE_IN_PLACE
            boolean aiRequestedSkip =
                    llmAssign != null
                            && ("LEAVE_IN_PLACE"
                                            .equalsIgnoreCase(
                                                    stringVal(llmAssign.get("folderPath"), ""))
                                    || "SKIP"
                                            .equalsIgnoreCase(
                                                    stringVal(llmAssign.get("action"), "")));

            if (deduplicateByContent && duplicateOf != null && !aiRequestedSkip) {
                duplicateCount++;
                duplicateBytesReclaimable += sizeBytes;
                String folderRel = "_Duplicates";
                Path destDir = OrganizationPathSafety.resolveFolderInsideRoot(rootPath, folderRel);
                String uniqueDest =
                        resolveDestinationForSource(
                                sourcePath, destDir.resolve(realFileName), occupiedLower);
                String finalName = Path.of(uniqueDest).getFileName().toString();
                String targetName = finalName.equals(realFileName) ? null : finalName;
                boolean sameSpot = uniqueDest.equals(sourcePath);

                PlannedFileOperation op =
                        new PlannedFileOperation(
                                opId,
                                sourcePath,
                                realFileName,
                                uniqueDest,
                                folderRel,
                                sameSpot ? OrganizationAction.SKIP : OrganizationAction.MOVE,
                                ConfidenceLevel.HIGH,
                                tags,
                                duplicateOf,
                                sizeBytes,
                                "Exact SHA-256 duplicate of " + Path.of(duplicateOf).getFileName(),
                                targetName,
                                redacted);
                operations.add(op);
                if (!sameSpot) {
                    filesToMove++;
                    directoriesToCreate.addAll(
                            OrganizationPathSafety.collectNestedDirsTopDown(rootPath, destDir));
                    opsByFolder.computeIfAbsent(folderRel, ignored -> new ArrayList<>()).add(op);
                    folderDescriptions.putIfAbsent(
                            folderRel,
                            "Exact byte-identical duplicate copies detected by SHA-256.");
                }
                continue;
            }

            if (aiRequestedSkip) {
                String reason =
                        llmAssign != null && !stringVal(llmAssign.get("reason"), "").isBlank()
                                ? stringVal(llmAssign.get("reason"), "")
                                : "Kept in place per your instructions.";
                operations.add(
                        new PlannedFileOperation(
                                opId,
                                sourcePath,
                                realFileName,
                                sourcePath,
                                "Leave in Place",
                                OrganizationAction.SKIP,
                                ConfidenceLevel.HIGH,
                                tags,
                                duplicateOf,
                                sizeBytes,
                                reason,
                                null,
                                redacted));
                continue;
            }

            String assignedFolder = null;
            String reason;
            ConfidenceLevel confidence;
            String suggestedRename = null;

            if (llmAssign != null) {
                String rawFolder = stringVal(llmAssign.get("folderPath"), "");
                if (!rawFolder.isBlank()) {
                    try {
                        assignedFolder =
                                OrganizationPathSafety.sanitizeRelativeFolderPath(
                                        rawFolder, maxFolderDepth);
                    } catch (CapabilityPolicyValidator.PolicyViolationException ex) {
                        warnings.add(
                                Map.of(
                                        "code",
                                        "UNSAFE_AI_FOLDER_SANITIZED",
                                        "fileName",
                                        realFileName,
                                        "message",
                                        "Replaced unsafe AI folder suggestion with deterministic"
                                                + " fallback."));
                    }
                }
                reason =
                        stringVal(llmAssign.get("reason"), "").isBlank()
                                ? "AI-grouped based on folder goal and file context."
                                : stringVal(llmAssign.get("reason"), "");
                confidence = parseConfidence(stringVal(llmAssign.get("confidence"), "HIGH"));

                // Opt-in AI renaming: strictly suppressed on redacted code/sensitive files
                if (allowAiRenaming && !redacted) {
                    String rawSuggestedName = stringVal(llmAssign.get("suggestedFileName"), "");
                    if (!rawSuggestedName.isBlank()) {
                        String sanitizedName =
                                OrganizationPathSafety.sanitizeTargetFileName(
                                        rawSuggestedName, realFileName);
                        if (!sanitizedName.equals(realFileName)) {
                            suggestedRename = sanitizedName;
                        }
                    }
                }
            } else {
                fallbackCount++;
                reason = "Deterministic fallback (" + baselineReason + ").";
                confidence = parseConfidence(stringVal(meta.get("baselineConfidence"), "MEDIUM"));
            }

            if (assignedFolder == null) {
                assignedFolder =
                        OrganizationPathSafety.sanitizeRelativeFolderPath(
                                baselineCategory, maxFolderDepth);
            }

            String desiredName = suggestedRename != null ? suggestedRename : realFileName;
            Path destDir = OrganizationPathSafety.resolveFolderInsideRoot(rootPath, assignedFolder);
            String uniqueDest =
                    resolveDestinationForSource(
                            sourcePath, destDir.resolve(desiredName), occupiedLower);
            String finalFileName = Path.of(uniqueDest).getFileName().toString();
            String effectiveTargetName = finalFileName.equals(realFileName) ? null : finalFileName;
            if (effectiveTargetName != null) {
                renamedCount++;
            }

            boolean sameSpot = uniqueDest.equals(sourcePath);
            OrganizationAction action =
                    sameSpot ? OrganizationAction.SKIP : OrganizationAction.MOVE;

            PlannedFileOperation op =
                    new PlannedFileOperation(
                            opId,
                            sourcePath,
                            realFileName,
                            uniqueDest,
                            assignedFolder,
                            action,
                            confidence,
                            tags,
                            duplicateOf,
                            sizeBytes,
                            reason,
                            effectiveTargetName,
                            redacted);
            operations.add(op);
            if (confidence == ConfidenceLevel.LOW) {
                lowConfidenceItems.add(op);
            }
            if (action == OrganizationAction.MOVE) {
                filesToMove++;
                directoriesToCreate.addAll(
                        OrganizationPathSafety.collectNestedDirsTopDown(rootPath, destDir));
                opsByFolder.computeIfAbsent(assignedFolder, ignored -> new ArrayList<>()).add(op);
            }
        }

        if (hallucinatedDropped > 0) {
            warnings.add(
                    Map.of(
                            "code",
                            "HALLUCINATED_IDS_IGNORED",
                            "message",
                            "Ignored "
                                    + hallucinatedDropped
                                    + " unknown file reference(s) returned by the model."));
        }
        if (fallbackCount > 0) {
            warnings.add(
                    Map.of(
                            "code",
                            "DETERMINISTIC_FALLBACK_APPLIED",
                            "message",
                            fallbackCount
                                    + " file(s) omitted by the model were assigned via"
                                    + " deterministic rules."));
        }

        List<ProposedFolderNode> proposedTree = new ArrayList<>();
        for (Map.Entry<String, List<PlannedFileOperation>> folderEntry : opsByFolder.entrySet()) {
            String folderRel = folderEntry.getKey();
            List<PlannedFileOperation> folderOps = folderEntry.getValue();
            long bytes = folderOps.stream().mapToLong(PlannedFileOperation::sizeBytes).sum();
            List<String> opIds = folderOps.stream().map(PlannedFileOperation::opId).toList();
            proposedTree.add(
                    new ProposedFolderNode(
                            folderRel,
                            rootPath.resolve(folderRel).toString(),
                            folderOps.size(),
                            bytes,
                            opIds,
                            folderDescriptions.get(folderRel)));
        }

        List<Map<String, Object>> skipped = new ArrayList<>();
        if (ignoredFiles != null) {
            skipped.addAll(ignoredFiles);
        }
        if (skippedDownloads != null) {
            skipped.addAll(skippedDownloads);
        }
        if (skippedUnreadable != null) {
            skipped.addAll(skippedUnreadable);
        }

        String assistantMessage = stringVal(safeLlm.get("assistantMessage"), "").trim();
        if (assistantMessage.isBlank()) {
            assistantMessage =
                    "Organized "
                            + filesToMove
                            + " file(s) across "
                            + proposedTree.size()
                            + " folder(s)"
                            + (renamedCount > 0
                                    ? " with " + renamedCount + " cleaner rename(s)"
                                    : "")
                            + ".";
        }

        List<String> suggestions = extractSuggestions(safeLlm.get("suggestions"));
        if (suggestions.isEmpty()) {
            suggestions =
                    List.of(
                            "Keep folders 1 level deep",
                            "Group financial documents by year",
                            "Leave installers in place");
        }

        int redactedCount =
                privacySummary != null
                                && privacySummary.get("redactedForAiCount") instanceof Number n
                        ? n.intValue()
                        : 0;
        int ignoredCount = ignoredFiles == null ? 0 : ignoredFiles.size();
        int skippedDueToErrorsCount = skippedUnreadable == null ? 0 : skippedUnreadable.size();
        int extractionSkippedCount = extractionWarnings == null ? 0 : extractionWarnings.size();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalFilesAnalyzed", fileIndex.size());
        summary.put("filesToMove", filesToMove);
        summary.put("filesSkipped", skipped.size() + (fileIndex.size() - filesToMove));
        summary.put("ignoredCount", ignoredCount);
        summary.put("skippedDueToErrorsCount", skippedDueToErrorsCount);
        summary.put("extractionSkippedCount", extractionSkippedCount);
        summary.put("warningsCount", warnings.size());
        summary.put("redactedForAiCount", redactedCount);
        summary.put("renamedCount", renamedCount);
        summary.put("proposedFolderCount", proposedTree.size());
        summary.put("duplicateCount", duplicateCount);
        summary.put("duplicateBytesReclaimable", duplicateBytesReclaimable);
        summary.put("lowConfidenceCount", lowConfidenceItems.size());
        summary.put("allowAiRenaming", allowAiRenaming);
        summary.put("plannerMode", "AI_POWERED");

        OrganizationPlan plan =
                new OrganizationPlan(
                        "plan_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12),
                        rootDirectory,
                        "LEAVE_IN_PLACE",
                        summary,
                        List.copyOf(directoriesToCreate),
                        operations,
                        lowConfidenceItems,
                        proposedTree,
                        skipped,
                        warnings);

        PlanDiffSummary diff = previousPlan == null ? null : computeDiff(previousPlan, plan);
        return new CompilationResult(plan, assistantMessage, suggestions, diff);
    }

    /** Computes what changed between the previous plan draft and the refined plan. */
    public PlanDiffSummary computeDiff(OrganizationPlan previous, OrganizationPlan updated) {
        Set<String> prevFolders = new HashSet<>();
        for (ProposedFolderNode node : previous.proposedTree()) {
            prevFolders.add(node.category());
        }
        Set<String> nextFolders = new HashSet<>();
        for (ProposedFolderNode node : updated.proposedTree()) {
            nextFolders.add(node.category());
        }

        int added = 0;
        for (String f : nextFolders) {
            if (!prevFolders.contains(f)) {
                added++;
            }
        }
        int removed = 0;
        for (String f : prevFolders) {
            if (!nextFolders.contains(f)) {
                removed++;
            }
        }

        Map<String, PlannedFileOperation> prevBySource = new HashMap<>();
        for (PlannedFileOperation op : previous.operations()) {
            prevBySource.put(op.sourcePath(), op);
        }

        int reassigned = 0;
        int renamed = 0;
        List<String> changedOpIds = new ArrayList<>();
        for (PlannedFileOperation op : updated.operations()) {
            PlannedFileOperation prev = prevBySource.get(op.sourcePath());
            if (prev == null) {
                changedOpIds.add(op.opId());
                continue;
            }
            boolean folderChanged =
                    !prev.assignedCategory().equals(op.assignedCategory())
                            || prev.action() != op.action();
            boolean nameChanged = !prev.effectiveFileName().equals(op.effectiveFileName());
            if (folderChanged) {
                reassigned++;
            }
            if (nameChanged) {
                renamed++;
            }
            if (folderChanged || nameChanged) {
                changedOpIds.add(op.opId());
            }
        }

        List<String> parts = new ArrayList<>();
        if (added > 0) parts.add("+" + added + " folder(s)");
        if (removed > 0) parts.add("-" + removed + " folder(s)");
        if (reassigned > 0) parts.add(reassigned + " file(s) reassigned");
        if (renamed > 0) parts.add(renamed + " file(s) renamed");
        String text = parts.isEmpty() ? "No structural changes." : String.join(" · ", parts);

        return new PlanDiffSummary(added, removed, reassigned, renamed, changedOpIds, text);
    }

    private static String resolveDestinationForSource(
            String sourcePath, Path desiredDest, Set<String> occupiedLower) {
        String desiredStr = desiredDest.toString();
        if (desiredStr.equals(sourcePath)) {
            return sourcePath;
        }
        String unique =
                OrganizationPathSafety.resolveSpaceNumberedDestination(desiredDest, occupiedLower);
        occupiedLower.add(unique.toLowerCase(Locale.ROOT));
        return unique;
    }

    @SuppressWarnings("unchecked")
    private static List<FileTag> parseTags(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<FileTag> tags = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                String tag = stringVal(m.get("tag"), stringVal(m.get("name"), ""));
                String source = stringVal(m.get("source"), "deterministic");
                double confidence =
                        m.get("confidence") instanceof Number n
                                ? n.doubleValue()
                                : (m.get("score") instanceof Number s ? s.doubleValue() : 0.7);
                String detail = stringVal(m.get("detail"), "Baseline signal");
                if (!tag.isBlank()) {
                    tags.add(new FileTag(tag, source, confidence, detail));
                }
            }
        }
        return tags;
    }

    private static ConfidenceLevel parseConfidence(String raw) {
        try {
            return ConfidenceLevel.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return ConfidenceLevel.MEDIUM;
        }
    }

    private static List<String> extractSuggestions(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s && !s.isBlank() && out.size() < 4) {
                out.add(s.trim());
            }
        }
        return out;
    }

    public static int parseMaxDepth(Object rawDepth) {
        String val = rawDepth instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : "NESTED_2";
        return switch (val) {
            case "FLAT_1" -> 1;
            case "NESTED_3" -> 3;
            default -> 2;
        };
    }

    private static String stringVal(Object raw, String fallback) {
        return raw instanceof String s ? s : fallback;
    }
}
