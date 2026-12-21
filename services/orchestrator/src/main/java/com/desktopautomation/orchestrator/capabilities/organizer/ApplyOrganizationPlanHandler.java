package com.desktopautomation.orchestrator.capabilities.organizer;

import com.desktopautomation.orchestrator.capabilities.organizer.model.ConfidenceLevel;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationAction;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationPlan;
import com.desktopautomation.orchestrator.capabilities.organizer.model.PlannedFileOperation;
import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.domain.JournalEntryStatus;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRecord;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.persistence.SqlitePersistenceProperties;
import com.desktopautomation.orchestrator.workflow.model.ReversibilityClass;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Reusable fault-tolerant batch plan executor shared by deterministic (Milestone 4) and future
 * AI/Hybrid (Milestone 6) organization workflows.
 *
 * <p>Writes intent into SQLite {@code action_journal} ({@code PLANNED -> RECORDED}) and an
 * independent JSON rollback manifest before executing atomic, non-overwriting moves via {@code
 * DesktopExecutionEngine}.
 */
@Component
public class ApplyOrganizationPlanHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "runtime.organization.apply_plan@1";

    private static final Logger log = LoggerFactory.getLogger(ApplyOrganizationPlanHandler.class);

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.WRITE,
                    "Apply a user-approved OrganizationPlan with Write-Ahead journaling and"
                            + " verification.");

    private static final CapabilityDescriptor MKDIR_DESC =
            new CapabilityDescriptor(
                    "native.fs.mkdir@1",
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.WRITE,
                    "Idempotently create directory within approved paths.");

    private static final CapabilityDescriptor MOVE_DESC =
            new CapabilityDescriptor(
                    "native.fs.move@1",
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.WRITE,
                    "Move or rename file within approved paths.");

    private static final CapabilityDescriptor RMDIR_IF_EMPTY_DESC =
            new CapabilityDescriptor(
                    "native.fs.rmdir_if_empty@1",
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.WRITE,
                    "Remove empty directory (ignoring disposable OS metadata) within approved"
                            + " paths.");

    private final ObjectMapper objectMapper;
    private final SqlitePersistenceProperties persistenceProperties;

    public ApplyOrganizationPlanHandler(
            ObjectMapper objectMapper, SqlitePersistenceProperties persistenceProperties) {
        this.objectMapper = objectMapper;
        this.persistenceProperties = persistenceProperties;
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        Object rawPlan = arguments.get("plan");
        if (rawPlan == null) {
            throw new IllegalArgumentException("Organization plan is required.");
        }
        OrganizationPlan plan = objectMapper.convertValue(rawPlan, OrganizationPlan.class);

        Map<String, Object> overrides =
                arguments.get("overrides") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();

        Set<String> excludedOps = extractStringSet(overrides.get("excludedOpIds"));
        Map<String, String> categoryOverrides =
                extractStringMap(overrides.get("categoryOverrides"));
        Map<String, String> renameOverrides = extractStringMap(overrides.get("renameOverrides"));
        String overriddenLowAction =
                overrides.get("lowConfidenceAction") instanceof String s && !s.isBlank()
                        ? s
                        : plan.defaultLowConfidenceAction();

        // Track already-applied operation IDs across pause/resume checkpoints so completed files
        // are never re-processed on resume.
        Set<String> completedOpIds = extractCompletedOpIds(context.checkpoint());

        // Resolve effective operations & destination directories after applying user overrides.
        // Track planned destination paths (case-insensitive) to resolve any similar-name conflicts
        // with clean " {number}" postfixes.
        Path rootPath = Path.of(plan.rootDirectory()).toAbsolutePath().normalize();
        List<EffectiveMove> effectiveMoves = new ArrayList<>();
        Set<String> neededDirs = new LinkedHashSet<>();
        Set<String> plannedDestLower = new HashSet<>();

        for (PlannedFileOperation op : plan.operations()) {
            if (excludedOps.contains(op.opId()) || completedOpIds.contains(op.opId())) {
                continue;
            }
            String overrideCat = categoryOverrides.get(op.opId());
            if ("LEAVE_IN_PLACE".equalsIgnoreCase(overrideCat)
                    || "SKIP".equalsIgnoreCase(overrideCat)) {
                continue;
            }

            String effectiveName = resolveEffectiveFileName(op, renameOverrides.get(op.opId()));

            if (overrideCat != null && !overrideCat.isBlank()) {
                String safeRelDir =
                        OrganizationPathSafety.sanitizeRelativeFolderPath(
                                overrideCat, OrganizationPathSafety.MAX_FOLDER_DEPTH);
                Path destFolder =
                        OrganizationPathSafety.resolveFolderInsideRoot(rootPath, safeRelDir);
                String uniqueDest =
                        OrganizationPathSafety.resolveSpaceNumberedDestination(
                                destFolder.resolve(effectiveName), plannedDestLower);
                if (!uniqueDest.equals(op.sourcePath())) {
                    plannedDestLower.add(uniqueDest.toLowerCase(Locale.ROOT));
                    neededDirs.addAll(
                            OrganizationPathSafety.collectNestedDirsTopDown(rootPath, destFolder));
                    effectiveMoves.add(
                            new EffectiveMove(
                                    op.opId(),
                                    op.sourcePath(),
                                    uniqueDest,
                                    safeRelDir,
                                    Path.of(uniqueDest).getFileName().toString()));
                }
                continue;
            }

            if (op.confidence() == ConfidenceLevel.LOW
                    && "MOVE_TO_NEEDS_REVIEW".equals(overriddenLowAction)
                    && op.action() == OrganizationAction.SKIP) {
                Path destFolder =
                        OrganizationPathSafety.resolveFolderInsideRoot(rootPath, "_Needs Review");
                String uniqueDest =
                        OrganizationPathSafety.resolveSpaceNumberedDestination(
                                destFolder.resolve(effectiveName), plannedDestLower);
                plannedDestLower.add(uniqueDest.toLowerCase(Locale.ROOT));
                neededDirs.addAll(
                        OrganizationPathSafety.collectNestedDirsTopDown(rootPath, destFolder));
                effectiveMoves.add(
                        new EffectiveMove(
                                op.opId(),
                                op.sourcePath(),
                                uniqueDest,
                                "_Needs Review",
                                Path.of(uniqueDest).getFileName().toString()));
                continue;
            }

            if (op.action() == OrganizationAction.SKIP) {
                continue;
            }

            Path rawDestPath = Path.of(op.proposedDestinationPath()).toAbsolutePath().normalize();
            Path destParent = rawDestPath.getParent();
            if (destParent == null || !destParent.startsWith(rootPath)) {
                throw new CapabilityPolicyValidator.PolicyViolationException(
                        "Proposed destination escapes approved root directory: "
                                + op.proposedDestinationPath());
            }
            Path candidateDest =
                    renameOverrides.containsKey(op.opId())
                            ? destParent.resolve(effectiveName)
                            : rawDestPath;
            String uniqueDest =
                    OrganizationPathSafety.resolveSpaceNumberedDestination(
                            candidateDest, plannedDestLower);
            if (uniqueDest.equals(op.sourcePath())) {
                continue;
            }
            plannedDestLower.add(uniqueDest.toLowerCase(Locale.ROOT));
            neededDirs.addAll(
                    OrganizationPathSafety.collectNestedDirsTopDown(rootPath, destParent));
            effectiveMoves.add(
                    new EffectiveMove(
                            op.opId(),
                            op.sourcePath(),
                            uniqueDest,
                            op.assignedCategory(),
                            Path.of(uniqueDest).getFileName().toString()));
        }

        // 1. Create needed target directories first & journal newly created ones as reversible.
        int dirsCreated = 0;
        for (String dir : neededDirs) {
            if (context.isPausedOrCancelled()) {
                break;
            }
            CapabilityInvokeResponse mkResp =
                    context.executionEngine()
                            .executeStep(
                                    context.executionId(),
                                    MKDIR_DESC,
                                    context.workflow().requiredCapabilities(),
                                    context.constraints(),
                                    context.scope(),
                                    Map.of("path", dir, "recursive", true),
                                    "Create category directory " + dir,
                                    null);
            if (!mkResp.isSuccess()) {
                throw new IllegalStateException(
                        "Failed to create directory '"
                                + dir
                                + "': "
                                + (mkResp.error() == null
                                        ? "unknown error"
                                        : mkResp.error().message()));
            }
            if (mkResp.result() != null && Boolean.TRUE.equals(mkResp.result().get("created"))) {
                dirsCreated++;
                context.journalRepository()
                        .record(
                                context.profileId(),
                                context.executionId(),
                                context.stepId(),
                                MKDIR_DESC.id(),
                                EffectClass.WRITE,
                                ReversibilityClass.REVERSIBLE,
                                Map.of("path", dir),
                                mkResp.evidence(),
                                Map.of(
                                        "capabilityId",
                                        "native.fs.rmdir_if_empty@1",
                                        "arguments",
                                        Map.of("path", dir)));
            }
        }

        // 2. Execute each move with Write-Ahead Journal + Manifest + safe collision fallback.
        int movedCount = 0;
        List<Map<String, Object>> failedItems = new ArrayList<>();
        List<Map<String, Object>> manifestEntries = new ArrayList<>();
        Set<Path> movedSourceParents = new LinkedHashSet<>();
        int totalPlanned = effectiveMoves.size();

        for (EffectiveMove move : effectiveMoves) {
            if (context.isPausedOrCancelled()) {
                break;
            }

            ActionJournalRecord plannedEntry =
                    context.journalRepository()
                            .recordPlanned(
                                    context.profileId(),
                                    context.executionId(),
                                    context.stepId(),
                                    MOVE_DESC.id(),
                                    EffectClass.WRITE,
                                    ReversibilityClass.REVERSIBLE,
                                    Map.of(
                                            "sourcePath",
                                            move.sourcePath(),
                                            "destinationPath",
                                            move.destinationPath(),
                                            "category",
                                            move.category()),
                                    Map.of(
                                            "capabilityId",
                                            MOVE_DESC.id(),
                                            "arguments",
                                            Map.of(
                                                    "sourcePath",
                                                    move.destinationPath(),
                                                    "destinationPath",
                                                    move.sourcePath(),
                                                    "overwrite",
                                                    false)));

            MoveOutcome outcome = executeNonOverwritingMove(context, move);
            if (outcome.success()) {
                movedCount++;
                completedOpIds.add(move.opId());
                collectSourceAncestors(rootPath, Path.of(move.sourcePath()), movedSourceParents);
                Map<String, Object> compensation =
                        Map.of(
                                "capabilityId",
                                MOVE_DESC.id(),
                                "arguments",
                                Map.of(
                                        "sourcePath",
                                        outcome.actualDestination(),
                                        "destinationPath",
                                        move.sourcePath(),
                                        "overwrite",
                                        false));
                context.journalRepository()
                        .markRecorded(
                                context.profileId(),
                                plannedEntry.id(),
                                outcome.evidence(),
                                compensation);

                manifestEntries.add(
                        Map.of(
                                "opId",
                                move.opId(),
                                "originalSourcePath",
                                move.sourcePath(),
                                "movedDestinationPath",
                                outcome.actualDestination(),
                                "category",
                                move.category()));
                writeRollbackManifestIfFileBacked(context.executionId(), manifestEntries);

                context.eventRepository()
                        .append(
                                context.profileId(),
                                context.executionId(),
                                ExecutionState.RUNNING,
                                "PLAN_ITEM_APPLIED",
                                "Moved '" + move.fileName() + "' to '" + move.category() + "'.",
                                context.stepId(),
                                Map.of(
                                        "completed",
                                        movedCount,
                                        "total",
                                        totalPlanned,
                                        "fileName",
                                        move.fileName(),
                                        "category",
                                        move.category()));
            } else {
                context.journalRepository()
                        .updateStatus(
                                context.profileId(),
                                plannedEntry.id(),
                                JournalEntryStatus.COMPENSATION_FAILED,
                                Map.of("error", outcome.errorMessage()));
                failedItems.add(
                        Map.of(
                                "opId",
                                move.opId(),
                                "fileName",
                                move.fileName(),
                                "sourcePath",
                                move.sourcePath(),
                                "destinationPath",
                                move.destinationPath(),
                                "error",
                                outcome.errorMessage(),
                                "reason",
                                outcome.errorMessage()));
            }
        }

        // 3. Optionally prune now-empty source subfolders bottom-up (strictly inside rootPath)
        // with reversible mkdir compensations so 1-click Undo restores the original tree intact.
        boolean removeEmptyFolders = !Boolean.FALSE.equals(arguments.get("removeEmptyFolders"));
        int emptyDirsRemoved = 0;
        if (removeEmptyFolders
                && !context.isPausedOrCancelled()
                && !movedSourceParents.isEmpty()
                && context.workflow().requiredCapabilities().contains(RMDIR_IF_EMPTY_DESC.id())) {
            Set<Path> protectedTargetDirs = new HashSet<>();
            for (String needed : neededDirs) {
                protectedTargetDirs.add(Path.of(needed).toAbsolutePath().normalize());
            }
            List<Path> pruneCandidates =
                    movedSourceParents.stream()
                            .filter(dir -> !protectedTargetDirs.contains(dir))
                            .sorted(
                                    Comparator.comparingInt(Path::getNameCount)
                                            .reversed()
                                            .thenComparing(Path::toString))
                            .toList();

            for (Path candidateDir : pruneCandidates) {
                if (context.isPausedOrCancelled()) {
                    break;
                }
                String dirStr = candidateDir.toString();
                CapabilityInvokeResponse rmResp =
                        context.executionEngine()
                                .executeStep(
                                        context.executionId(),
                                        RMDIR_IF_EMPTY_DESC,
                                        context.workflow().requiredCapabilities(),
                                        context.constraints(),
                                        context.scope(),
                                        Map.of("path", dirStr),
                                        "Remove empty source directory " + dirStr,
                                        null);
                if (rmResp.isSuccess()
                        && rmResp.result() != null
                        && Boolean.TRUE.equals(rmResp.result().get("removed"))) {
                    emptyDirsRemoved++;
                    context.journalRepository()
                            .record(
                                    context.profileId(),
                                    context.executionId(),
                                    context.stepId(),
                                    RMDIR_IF_EMPTY_DESC.id(),
                                    EffectClass.WRITE,
                                    ReversibilityClass.REVERSIBLE,
                                    Map.of("path", dirStr),
                                    rmResp.evidence(),
                                    Map.of(
                                            "capabilityId",
                                            MKDIR_DESC.id(),
                                            "arguments",
                                            Map.of("path", dirStr, "recursive", true)));
                }
            }

            if (emptyDirsRemoved > 0) {
                context.eventRepository()
                        .append(
                                context.profileId(),
                                context.executionId(),
                                ExecutionState.RUNNING,
                                "EMPTY_FOLDERS_PRUNED",
                                "Removed "
                                        + emptyDirsRemoved
                                        + " empty subfolder(s) after organizing.",
                                context.stepId(),
                                Map.of("emptyDirectoriesRemoved", emptyDirsRemoved));
            }
        }

        if (!failedItems.isEmpty()) {
            context.eventRepository()
                    .append(
                            context.profileId(),
                            context.executionId(),
                            ExecutionState.RUNNING,
                            "APPLY_ITEMS_SKIPPED",
                            "Skipped "
                                    + failedItems.size()
                                    + " file(s) due to file lock or OS move error.",
                            context.stepId(),
                            Map.of("failedCount", failedItems.size(), "movedCount", movedCount));
        }

        // Persist completedOpIds into checkpoint so pause/resume skips already-moved items.
        context.checkpoint().put("appliedOpIds", new ArrayList<>(completedOpIds));

        String manifestPath =
                writeRollbackManifestIfFileBacked(context.executionId(), manifestEntries);
        boolean verified = totalPlanned == 0 || movedCount > 0;
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("verified", verified);
        summary.put("partialSuccess", !failedItems.isEmpty() && movedCount > 0);
        summary.put("movedCount", movedCount);
        summary.put("failedCount", failedItems.size());
        summary.put("skippedDueToErrorsCount", failedItems.size());
        summary.put("excludedCount", excludedOps.size());
        summary.put("directoriesCreated", dirsCreated);
        summary.put("emptyDirectoriesRemoved", emptyDirsRemoved);
        summary.put("failedItems", failedItems);
        if (!plan.skipped().isEmpty()) {
            summary.put("planSkipped", plan.skipped());
        }
        if (!plan.warnings().isEmpty()) {
            summary.put("planWarnings", plan.warnings());
        }
        if (manifestPath != null) {
            summary.put("rollbackManifestPath", manifestPath);
        }
        return summary;
    }

    private MoveOutcome executeNonOverwritingMove(
            LocalCapabilityContext context, EffectiveMove move) {
        CapabilityInvokeResponse resp =
                invokeMove(context, move.sourcePath(), move.destinationPath());
        if (resp.isSuccess()) {
            return new MoveOutcome(true, move.destinationPath(), resp.evidence(), null);
        }

        // If destination appeared on disk after scan, retry with deterministic " {number}" suffix.
        if (resp.error() != null
                && resp.error().message() != null
                && resp.error().message().contains("already exists")) {
            Set<String> triedLower = new HashSet<>();
            triedLower.add(move.destinationPath().toLowerCase(Locale.ROOT));
            for (int attempt = 0; attempt < 5; attempt++) {
                String altDest =
                        OrganizationPathSafety.resolveSpaceNumberedDestination(
                                Path.of(move.destinationPath()), triedLower);
                triedLower.add(altDest.toLowerCase(Locale.ROOT));
                CapabilityInvokeResponse retry = invokeMove(context, move.sourcePath(), altDest);
                if (retry.isSuccess()) {
                    return new MoveOutcome(true, altDest, retry.evidence(), null);
                }
                if (retry.error() == null
                        || retry.error().message() == null
                        || !retry.error().message().contains("already exists")) {
                    return new MoveOutcome(
                            false,
                            altDest,
                            null,
                            retry.error() == null ? "Move retry failed." : retry.error().message());
                }
            }
            return new MoveOutcome(
                    false,
                    move.destinationPath(),
                    null,
                    "Destination filename conflict could not be resolved after retries.");
        }

        return new MoveOutcome(
                false,
                move.destinationPath(),
                null,
                resp.error() == null ? "Move failed." : resp.error().message());
    }

    private CapabilityInvokeResponse invokeMove(
            LocalCapabilityContext context, String sourcePath, String destinationPath) {
        return context.executionEngine()
                .executeStep(
                        context.executionId(),
                        MOVE_DESC,
                        context.workflow().requiredCapabilities(),
                        context.constraints(),
                        context.scope(),
                        Map.of(
                                "sourcePath",
                                sourcePath,
                                "destinationPath",
                                destinationPath,
                                "overwrite",
                                false),
                        "Move file to organized folder",
                        res -> res != null && Boolean.TRUE.equals(res.get("destinationExists")));
    }

    private String writeRollbackManifestIfFileBacked(
            String executionId, List<Map<String, Object>> entries) {
        if (entries.isEmpty()) {
            return null;
        }
        String dbPath = persistenceProperties.dbPath();
        if (dbPath == null || dbPath.isBlank() || dbPath.contains(":memory:")) {
            return null;
        }
        try {
            Path parent = Path.of(dbPath).toAbsolutePath().normalize().getParent();
            if (parent == null) {
                return null;
            }
            Path rollbackDir = parent.resolve("rollbacks");
            Files.createDirectories(rollbackDir);
            Path manifestFile = rollbackDir.resolve(executionId + ".json");
            Map<String, Object> doc =
                    Map.of(
                            "executionId",
                            executionId,
                            "updatedAt",
                            Instant.now().toString(),
                            "entries",
                            entries);
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(manifestFile.toFile(), doc);
            return manifestFile.toString();
        } catch (IOException ex) {
            log.warn("Unable to write standalone rollback manifest: {}", ex.getMessage());
            return null;
        }
    }

    private static String resolveEffectiveFileName(PlannedFileOperation op, String renameOverride) {
        if (renameOverride != null && !renameOverride.isBlank()) {
            if ("__KEEP_ORIGINAL__".equals(renameOverride)) {
                return op.fileName();
            }
            return OrganizationPathSafety.sanitizeTargetFileName(renameOverride, op.fileName());
        }
        if (op.targetFileName() != null && !op.targetFileName().isBlank()) {
            return OrganizationPathSafety.sanitizeTargetFileName(
                    op.targetFileName(), op.fileName());
        }
        return op.fileName();
    }

    private static Set<String> extractStringSet(Object raw) {
        Set<String> set = new HashSet<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String s && !s.isBlank()) {
                    set.add(s.trim());
                }
            }
        }
        return set;
    }

    private static Map<String, String> extractStringMap(Object raw) {
        Map<String, String> map = new HashMap<>();
        if (raw instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> entry : m.entrySet()) {
                if (entry.getKey() != null && entry.getValue() instanceof String v) {
                    map.put(String.valueOf(entry.getKey()), v.trim());
                }
            }
        }
        return map;
    }

    private static void collectSourceAncestors(
            Path rootPath, Path sourceFile, Set<Path> collector) {
        Path normalizedRoot = rootPath.toAbsolutePath().normalize();
        Path current = sourceFile.toAbsolutePath().normalize().getParent();
        while (current != null
                && !current.equals(normalizedRoot)
                && current.startsWith(normalizedRoot)) {
            collector.add(current);
            current = current.getParent();
        }
    }

    private static Set<String> extractCompletedOpIds(Map<String, Object> checkpoint) {
        Set<String> set = new LinkedHashSet<>();
        if (checkpoint != null && checkpoint.get("appliedOpIds") instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String s) {
                    set.add(s);
                }
            }
        }
        return set;
    }

    private record EffectiveMove(
            String opId,
            String sourcePath,
            String destinationPath,
            String category,
            String fileName) {}

    private record MoveOutcome(
            boolean success,
            String actualDestination,
            Map<String, Object> evidence,
            String errorMessage) {}
}
