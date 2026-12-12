package com.desktopautomation.orchestrator.execution.domain;

import com.desktopautomation.orchestrator.engine.domain.DesktopExecutionEngine;
import com.desktopautomation.orchestrator.engine.domain.InteractionConstraints;
import com.desktopautomation.orchestrator.execution.api.ExecutionResponse;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRepository;
import com.desktopautomation.orchestrator.execution.persistence.ApprovalRepository;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionApprovalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRepository;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRepository;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.web.ConflictException;
import com.desktopautomation.orchestrator.platform.web.ResourceNotFoundException;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowCatalogService;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Conflict-safe one-click rollback service transitioning completed executions through {@code
 * COMPENSATING} and replaying compensatable {@code action_journal} entries in reverse order.
 */
@Service
public class RollbackService {

    private static final CapabilityDescriptor MOVE_DESC =
            new CapabilityDescriptor(
                    "native.fs.move@1",
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.WRITE,
                    "Restore moved file to original path.");

    private static final CapabilityDescriptor RMDIR_DESC =
            new CapabilityDescriptor(
                    "native.fs.rmdir_if_empty@1",
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.WRITE,
                    "Remove newly created empty directory.");

    private final ExecutionRepository executionRepository;
    private final ExecutionEventRepository eventRepository;
    private final ApprovalRepository approvalRepository;
    private final ActionJournalRepository journalRepository;
    private final WorkflowCatalogService workflowCatalog;
    private final DesktopExecutionEngine executionEngine;
    private final TransactionTemplate transactionTemplate;

    public RollbackService(
            ExecutionRepository executionRepository,
            ExecutionEventRepository eventRepository,
            ApprovalRepository approvalRepository,
            ActionJournalRepository journalRepository,
            WorkflowCatalogService workflowCatalog,
            DesktopExecutionEngine executionEngine,
            TransactionTemplate transactionTemplate) {
        this.executionRepository = executionRepository;
        this.eventRepository = eventRepository;
        this.approvalRepository = approvalRepository;
        this.journalRepository = journalRepository;
        this.workflowCatalog = workflowCatalog;
        this.executionEngine = executionEngine;
        this.transactionTemplate = transactionTemplate;
    }

    @SuppressWarnings("unchecked")
    public ExecutionResponse undoExecution(String profileId, String executionId) {
        ExecutionRecord record =
                executionRepository
                        .findById(profileId, executionId)
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "Execution '" + executionId + "' was not found."));

        if (!record.state().isTerminal()) {
            throw new ConflictException(
                    "Only completed, failed, or cancelled executions can be rolled back (current: "
                            + record.state()
                            + ").");
        }

        List<ActionJournalRecord> compensatable =
                journalRepository.listCompensatable(profileId, executionId);
        if (compensatable.isEmpty()) {
            throw new ConflictException(
                    "No reversible actions are available to undo for execution '"
                            + executionId
                            + "'.");
        }

        WorkflowPackage workflow =
                workflowCatalog.getWorkflow(
                        profileId, record.workflowId(), record.workflowVersion());
        InteractionConstraints constraints =
                new InteractionConstraints(
                        workflow.interactionConstraints().allowedStrategies(),
                        false,
                        workflow.interactionConstraints().allowedAppBundleIds(),
                        record.scope().allowedPaths());

        // Transition terminal state -> COMPENSATING atomically before reversing side effects.
        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    profileId,
                    executionId,
                    ExecutionState.COMPENSATING,
                    record.currentStepId(),
                    record.inputs(),
                    record.scope(),
                    record.checkpoint(),
                    record.summary(),
                    null,
                    null);
            eventRepository.append(
                    profileId,
                    executionId,
                    ExecutionState.COMPENSATING,
                    "EXECUTION_COMPENSATING",
                    "Rolling back " + compensatable.size() + " recorded operation(s).",
                    null,
                    Map.of("actionCount", compensatable.size()));
        });

        // Reverse order: restore moved files first, then clean up created empty directories.
        List<ActionJournalRecord> fileMoves = new ArrayList<>();
        List<ActionJournalRecord> dirCreates = new ArrayList<>();
        for (ActionJournalRecord entry : compensatable) {
            if (entry.compensation() == null) {
                continue;
            }
            Object capObj = entry.compensation().get("capabilityId");
            if ("native.fs.move@1".equals(capObj)) {
                fileMoves.add(entry);
            } else if ("native.fs.rmdir_if_empty@1".equals(capObj)) {
                dirCreates.add(entry);
            }
        }

        int restoredCount = 0;
        int removedDirs = 0;
        List<Map<String, Object>> failures = new ArrayList<>();

        for (ActionJournalRecord entry : fileMoves) {
            Map<String, Object> args =
                    entry.compensation().get("arguments") instanceof Map<?, ?> m
                            ? (Map<String, Object>) m
                            : Map.of();
            CapabilityInvokeResponse resp =
                    executionEngine.executeStep(
                            executionId,
                            MOVE_DESC,
                            workflow.requiredCapabilities(),
                            constraints,
                            record.scope(),
                            args,
                            "Rollback file move",
                            res ->
                                    res != null
                                            && Boolean.TRUE.equals(res.get("destinationExists")));

            if (resp.isSuccess()) {
                restoredCount++;
                journalRepository.updateStatus(
                        profileId, entry.id(), JournalEntryStatus.COMPENSATED, resp.evidence());
            } else {
                String msg =
                        resp.error() == null ? "Rollback move failed." : resp.error().message();
                journalRepository.updateStatus(
                        profileId,
                        entry.id(),
                        JournalEntryStatus.COMPENSATION_FAILED,
                        Map.of("error", msg));
                failures.add(Map.of("journalId", entry.id(), "error", msg, "arguments", args));
            }
        }

        for (ActionJournalRecord entry : dirCreates) {
            Map<String, Object> args =
                    entry.compensation().get("arguments") instanceof Map<?, ?> m
                            ? (Map<String, Object>) m
                            : Map.of();
            CapabilityInvokeResponse resp =
                    executionEngine.executeStep(
                            executionId,
                            RMDIR_DESC,
                            workflow.requiredCapabilities(),
                            constraints,
                            record.scope(),
                            args,
                            "Cleanup created empty folder",
                            null);
            if (resp.isSuccess()) {
                if (resp.result() != null && Boolean.TRUE.equals(resp.result().get("removed"))) {
                    removedDirs++;
                }
                journalRepository.updateStatus(
                        profileId, entry.id(), JournalEntryStatus.COMPENSATED, resp.result());
            } else {
                String msg =
                        resp.error() == null ? "Directory cleanup failed." : resp.error().message();
                journalRepository.updateStatus(
                        profileId,
                        entry.id(),
                        JournalEntryStatus.COMPENSATION_FAILED,
                        Map.of("error", msg));
            }
        }

        Map<String, Object> rollbackSummary = new LinkedHashMap<>();
        rollbackSummary.put("restoredCount", restoredCount);
        rollbackSummary.put("removedEmptyDirs", removedDirs);
        rollbackSummary.put("failedCount", failures.size());
        rollbackSummary.put("failures", failures);
        rollbackSummary.put("completedAt", Instant.now().toString());

        Map<String, Object> mergedSummary = new LinkedHashMap<>();
        if (record.summary() != null) {
            mergedSummary.putAll(record.summary());
        }
        mergedSummary.put("rollback", rollbackSummary);

        ExecutionState finalState =
                failures.isEmpty() ? ExecutionState.CANCELLED : ExecutionState.FAILED;
        Map<String, Object> finalError =
                failures.isEmpty()
                        ? null
                        : Map.of(
                                "code",
                                "PARTIAL_COMPENSATION_FAILURE",
                                "message",
                                failures.size()
                                        + " item(s) could not be restored without overwriting"
                                        + " existing files.");
        Instant completedAt = Instant.now();

        final int finalRestored = restoredCount;
        final int finalRemovedDirs = removedDirs;
        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    profileId,
                    executionId,
                    finalState,
                    record.currentStepId(),
                    record.inputs(),
                    record.scope(),
                    record.checkpoint(),
                    mergedSummary,
                    finalError,
                    completedAt);
            eventRepository.append(
                    profileId,
                    executionId,
                    finalState,
                    "EXECUTION_ROLLED_BACK",
                    "Restored "
                            + finalRestored
                            + " file(s) and cleaned up "
                            + finalRemovedDirs
                            + " empty folder(s).",
                    null,
                    rollbackSummary);
        });

        ExecutionRecord updated =
                executionRepository.findById(profileId, executionId).orElseThrow();
        ExecutionApprovalRecord pending =
                approvalRepository.findPendingByExecution(profileId, executionId).orElse(null);
        return ExecutionResponse.from(updated, pending);
    }
}
