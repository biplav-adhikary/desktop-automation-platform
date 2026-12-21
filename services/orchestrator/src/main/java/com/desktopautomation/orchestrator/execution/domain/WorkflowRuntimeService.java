package com.desktopautomation.orchestrator.execution.domain;

import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import com.desktopautomation.orchestrator.engine.domain.DesktopExecutionEngine;
import com.desktopautomation.orchestrator.engine.domain.InteractionConstraints;
import com.desktopautomation.orchestrator.engine.domain.WindowObservationPolicy;
import com.desktopautomation.orchestrator.execution.api.ApprovalDecisionRequest;
import com.desktopautomation.orchestrator.execution.api.ExecutionResponse;
import com.desktopautomation.orchestrator.execution.api.StartExecutionRequest;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRepository;
import com.desktopautomation.orchestrator.execution.persistence.ApprovalRepository;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionApprovalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRepository;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRepository;
import com.desktopautomation.orchestrator.llm.domain.ModelGateway;
import com.desktopautomation.orchestrator.llm.domain.ModelGatewayException;
import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import com.desktopautomation.orchestrator.llm.domain.ModelRequest;
import com.desktopautomation.orchestrator.llm.domain.ModelResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityError;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityErrorCode;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeCapabilityClient;
import com.desktopautomation.orchestrator.platform.web.ConflictException;
import com.desktopautomation.orchestrator.platform.web.ResourceNotFoundException;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowCatalogService;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowValidator;
import com.desktopautomation.orchestrator.workflow.model.ReversibilityClass;
import com.desktopautomation.orchestrator.workflow.model.StepType;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import com.desktopautomation.orchestrator.workflow.model.WorkflowStep;
import jakarta.annotation.PreDestroy;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Durable workflow runtime managing the 10-state execution lifecycle, transactional checkpointing,
 * explicit approvals, cooperative pause/resume/cancel, and capability dispatch via {@link
 * DesktopExecutionEngine}.
 */
@Service
public class WorkflowRuntimeService {

    private static final Logger log = LoggerFactory.getLogger(WorkflowRuntimeService.class);
    private static final int MAX_STEPS_PER_EXECUTION = 100;
    private static final int MAX_PLAN_REFINEMENT_TURNS = 12;
    private static final int MAX_REPORT_REFINEMENT_TURNS = 6;
    private static final int MAX_REFINEMENT_INSTRUCTION_CHARS = 1_000;

    private final WorkflowCatalogService workflowCatalog;
    private final WorkflowValidator workflowValidator;
    private final ExecutionRepository executionRepository;
    private final ExecutionEventRepository eventRepository;
    private final ApprovalRepository approvalRepository;
    private final ActionJournalRepository journalRepository;
    private final DesktopExecutionEngine executionEngine;
    private final NativeCapabilityClient nativeClient;
    private final CapabilityPolicyValidator policyValidator;
    private final LocalCapabilityRegistry localCapabilityRegistry;
    private final ModelGateway modelGateway;
    private final TemplateResolver templateResolver;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, PlanRefinerPort> planRefiners;
    private final Map<String, ReportRefinerPort> reportRefiners;

    private final ConcurrentHashMap<String, ControlSignal> activeSignals =
            new ConcurrentHashMap<>();
    private final ExecutorService asyncExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public WorkflowRuntimeService(
            WorkflowCatalogService workflowCatalog,
            WorkflowValidator workflowValidator,
            ExecutionRepository executionRepository,
            ExecutionEventRepository eventRepository,
            ApprovalRepository approvalRepository,
            ActionJournalRepository journalRepository,
            DesktopExecutionEngine executionEngine,
            NativeCapabilityClient nativeClient,
            CapabilityPolicyValidator policyValidator,
            LocalCapabilityRegistry localCapabilityRegistry,
            ModelGateway modelGateway,
            TemplateResolver templateResolver,
            TransactionTemplate transactionTemplate,
            List<PlanRefinerPort> planRefinerPorts,
            List<ReportRefinerPort> reportRefinerPorts) {
        this.workflowCatalog = workflowCatalog;
        this.workflowValidator = workflowValidator;
        this.executionRepository = executionRepository;
        this.eventRepository = eventRepository;
        this.approvalRepository = approvalRepository;
        this.journalRepository = journalRepository;
        this.executionEngine = executionEngine;
        this.nativeClient = nativeClient;
        this.policyValidator = policyValidator;
        this.localCapabilityRegistry = localCapabilityRegistry;
        this.modelGateway = modelGateway;
        this.templateResolver = templateResolver;
        this.transactionTemplate = transactionTemplate;
        Map<String, PlanRefinerPort> refinerMap = new LinkedHashMap<>();
        if (planRefinerPorts != null) {
            for (PlanRefinerPort port : planRefinerPorts) {
                refinerMap.put(port.workflowId(), port);
            }
        }
        this.planRefiners = Map.copyOf(refinerMap);
        Map<String, ReportRefinerPort> reportRefinerMap = new LinkedHashMap<>();
        if (reportRefinerPorts != null) {
            for (ReportRefinerPort port : reportRefinerPorts) {
                reportRefinerMap.put(port.workflowId(), port);
            }
        }
        this.reportRefiners = Map.copyOf(reportRefinerMap);
    }

    @PreDestroy
    void shutdownExecutor() {
        asyncExecutor.shutdownNow();
    }

    public ExecutionResponse startExecution(String profileId, StartExecutionRequest request) {
        return startExecution(profileId, request, false);
    }

    public ExecutionResponse startExecution(
            String profileId, StartExecutionRequest request, boolean async) {
        if (request == null || request.workflowId() == null || request.workflowId().isBlank()) {
            throw new IllegalArgumentException("workflowId is required.");
        }

        WorkflowPackage workflow =
                workflowCatalog.getWorkflow(
                        profileId, request.workflowId().trim(), request.workflowVersion());

        String executionId = "exec_" + UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        boolean effectiveVisualControl =
                workflow.interactionConstraints().allowVisualControl()
                        && request.allowVisualControl();

        Map<String, Object> initialCheckpoint = new LinkedHashMap<>();
        initialCheckpoint.put("steps", new LinkedHashMap<String, Object>());
        initialCheckpoint.put("executedStepCount", 0);

        ExecutionRecord queued =
                new ExecutionRecord(
                        executionId,
                        profileId,
                        workflow.id(),
                        workflow.version(),
                        ExecutionState.QUEUED,
                        sanitizeMap(request.inputs()),
                        request.grantedScope(),
                        effectiveVisualControl,
                        workflow.steps().getFirst().id(),
                        initialCheckpoint,
                        null,
                        null,
                        now,
                        now,
                        null);

        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.insert(queued);
            eventRepository.append(
                    profileId,
                    executionId,
                    ExecutionState.QUEUED,
                    "EXECUTION_QUEUED",
                    "Queued workflow '" + workflow.id() + "' (" + workflow.version() + ").",
                    null,
                    Map.of("workflowId", workflow.id(), "workflowVersion", workflow.version()));
        });

        // Transition QUEUED -> VALIDATING
        transitionSimple(
                queued,
                ExecutionState.VALIDATING,
                "EXECUTION_VALIDATING",
                "Validating workflow inputs and resource scope.",
                null,
                Map.of());

        Map<String, Object> normalizedInputs;
        try {
            normalizedInputs =
                    workflowValidator.validateAndNormalizeInputs(workflow, request.inputs());
        } catch (IllegalArgumentException ex) {
            ExecutionRecord failed =
                    failExecution(
                            queued,
                            "INVALID_INPUT",
                            ex.getMessage(),
                            null,
                            queued.inputs(),
                            queued.scope(),
                            queued.checkpoint());
            return toResponse(failed);
        }

        InvocationScope derivedScope;
        try {
            derivedScope = deriveExecutionScope(workflow, normalizedInputs, request.grantedScope());
        } catch (CapabilityPolicyValidator.PolicyViolationException ex) {
            failExecution(
                    queued,
                    "POLICY_DENIED",
                    ex.getMessage(),
                    null,
                    sanitizeMap(normalizedInputs),
                    request.grantedScope(),
                    queued.checkpoint());
            throw ex;
        }

        ExecutionRecord running =
                new ExecutionRecord(
                        queued.id(),
                        queued.profileId(),
                        queued.workflowId(),
                        queued.workflowVersion(),
                        ExecutionState.RUNNING,
                        sanitizeMap(normalizedInputs),
                        derivedScope,
                        effectiveVisualControl,
                        workflow.steps().getFirst().id(),
                        initialCheckpoint,
                        null,
                        null,
                        queued.createdAt(),
                        Instant.now(),
                        null);

        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    profileId,
                    executionId,
                    ExecutionState.RUNNING,
                    running.currentStepId(),
                    running.inputs(),
                    running.scope(),
                    running.checkpoint(),
                    null,
                    null,
                    null);
            eventRepository.append(
                    profileId,
                    executionId,
                    ExecutionState.RUNNING,
                    "EXECUTION_STARTED",
                    "Started execution of workflow '" + workflow.id() + "'.",
                    running.currentStepId(),
                    Map.of());
        });

        if (async) {
            asyncExecutor.submit(() -> driveExecutionSafely(running, workflow));
            return toResponse(running);
        }

        ExecutionRecord finalState = driveExecution(running, workflow);
        return toResponse(finalState);
    }

    public ExecutionResponse getExecution(String profileId, String executionId) {
        ExecutionRecord record = requireExecution(profileId, executionId);
        return toResponse(record);
    }

    public List<ExecutionResponse> listExecutions(
            String profileId, ExecutionState state, String workflowId, int limit) {
        return executionRepository.list(profileId, state, workflowId, limit).stream()
                .map(this::toResponse)
                .toList();
    }

    public ExecutionResponse pauseExecution(String profileId, String executionId) {
        ExecutionRecord record = requireExecution(profileId, executionId);
        if (record.state().isTerminal()) {
            throw new ConflictException(
                    "Cannot pause execution in terminal state " + record.state() + ".");
        }
        if (record.state() == ExecutionState.PAUSED) {
            return toResponse(record);
        }

        ControlSignal signal = activeSignals.get(executionId);
        if (signal != null) {
            signal.pauseRequested.set(true);
            return toResponse(requireExecution(profileId, executionId));
        }

        ExecutionRecord paused =
                transitionSimple(
                        record,
                        ExecutionState.PAUSED,
                        "EXECUTION_PAUSED",
                        "Execution paused by request.",
                        record.currentStepId(),
                        Map.of("previousState", record.state().name()));
        return toResponse(paused);
    }

    public ExecutionResponse resumeExecution(String profileId, String executionId) {
        ExecutionRecord record = requireExecution(profileId, executionId);
        if (record.state() != ExecutionState.PAUSED
                && record.state() != ExecutionState.AWAITING_PERMISSION) {
            throw new ConflictException(
                    "Only PAUSED or AWAITING_PERMISSION executions can be resumed (current: "
                            + record.state()
                            + ").");
        }

        WorkflowPackage workflow =
                workflowCatalog.getWorkflow(
                        profileId, record.workflowId(), record.workflowVersion());

        ExecutionState previous = record.state();
        if (previous == ExecutionState.AWAITING_PERMISSION) {
            record =
                    transitionSimple(
                            record,
                            ExecutionState.VALIDATING,
                            "EXECUTION_REVALIDATING",
                            "Revalidating permissions before resuming execution.",
                            record.currentStepId(),
                            Map.of());
        }

        ExecutionRecord running =
                transitionSimple(
                        record,
                        ExecutionState.RUNNING,
                        "EXECUTION_RESUMED",
                        "Resumed execution from step '" + record.currentStepId() + "'.",
                        record.currentStepId(),
                        Map.of("resumedFrom", previous.name()));

        ExecutionRecord result = driveExecution(running, workflow);
        return toResponse(result);
    }

    public ExecutionResponse cancelExecution(String profileId, String executionId) {
        ExecutionRecord record = requireExecution(profileId, executionId);
        if (record.state().isTerminal()) {
            throw new ConflictException(
                    "Execution is already in terminal state " + record.state() + ".");
        }

        ControlSignal signal = activeSignals.get(executionId);
        if (signal != null) {
            signal.cancelRequested.set(true);
            return toResponse(requireExecution(profileId, executionId));
        }

        ExecutionRecord cancelled = cancelCommitted(record, "Execution cancelled by request.");
        return toResponse(cancelled);
    }

    public ExecutionResponse decideApproval(
            String profileId,
            String executionId,
            String approvalId,
            ApprovalDecisionRequest request) {
        return decideApproval(profileId, executionId, approvalId, request, false);
    }

    public ExecutionResponse decideApproval(
            String profileId,
            String executionId,
            String approvalId,
            ApprovalDecisionRequest request,
            boolean async) {
        if (request == null || request.decision() == null) {
            throw new IllegalArgumentException(
                    "Approval decision (APPROVE or REJECT) is required.");
        }

        ExecutionRecord record = requireExecution(profileId, executionId);
        if (record.state() != ExecutionState.AWAITING_APPROVAL) {
            throw new ConflictException(
                    "Execution is not awaiting approval (current state: " + record.state() + ").");
        }

        ExecutionApprovalRecord approval =
                approvalRepository
                        .findById(profileId, executionId, approvalId)
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "Approval '" + approvalId + "' was not found."));
        if (approval.status() != ApprovalStatus.PENDING) {
            throw new ConflictException(
                    "Approval '"
                            + approvalId
                            + "' has already been decided ("
                            + approval.status()
                            + ").");
        }

        WorkflowPackage workflow =
                workflowCatalog.getWorkflow(
                        profileId, record.workflowId(), record.workflowVersion());
        WorkflowStep approvalStep = findStep(workflow, approval.stepId());

        if (request.decision() == ApprovalDecision.REJECT) {
            Instant completedAt = Instant.now();
            Map<String, Object> error =
                    Map.of(
                            "code",
                            "APPROVAL_REJECTED",
                            "message",
                            request.note() == null || request.note().isBlank()
                                    ? "Approval was rejected."
                                    : request.note());
            transactionTemplate.executeWithoutResult(status -> {
                approvalRepository.decide(
                        profileId, approvalId, ApprovalStatus.REJECTED, request.note());
                executionRepository.updateStateAndCheckpoint(
                        profileId,
                        executionId,
                        ExecutionState.CANCELLED,
                        record.currentStepId(),
                        record.inputs(),
                        record.scope(),
                        record.checkpoint(),
                        null,
                        error,
                        completedAt);
                eventRepository.append(
                        profileId,
                        executionId,
                        ExecutionState.CANCELLED,
                        "APPROVAL_REJECTED",
                        "Approval rejected for step '" + approval.stepId() + "'.",
                        approval.stepId(),
                        Map.of("approvalId", approvalId));
                eventRepository.append(
                        profileId,
                        executionId,
                        ExecutionState.CANCELLED,
                        "EXECUTION_CANCELLED",
                        "Execution cancelled after approval rejection.",
                        approval.stepId(),
                        Map.of("approvalId", approvalId));
            });
            return toResponse(requireExecution(profileId, executionId));
        }

        // APPROVE: record approval output, advance to next step, transition to RUNNING, then drive.
        Map<String, Object> mutableCheckpoint = copyCheckpoint(record.checkpoint());
        Map<String, Object> stepsMap = getMutableStepsMap(mutableCheckpoint);
        Map<String, Object> approvalStepOut = new LinkedHashMap<>();
        approvalStepOut.put("approvalId", approvalId);
        approvalStepOut.put("decision", ApprovalDecision.APPROVE.name());
        if (request.note() != null && !request.note().isBlank()) {
            approvalStepOut.put("note", request.note());
        }
        if (request.overrides() != null && !request.overrides().isEmpty()) {
            approvalStepOut.put("overrides", request.overrides());
        }
        stepsMap.put(approval.stepId(), approvalStepOut);
        incrementExecutedStepCount(mutableCheckpoint);

        String nextStepId = approvalStep == null ? null : approvalStep.next();

        transactionTemplate.executeWithoutResult(status -> {
            approvalRepository.decide(
                    profileId, approvalId, ApprovalStatus.APPROVED, request.note());
            executionRepository.updateStateAndCheckpoint(
                    profileId,
                    executionId,
                    ExecutionState.RUNNING,
                    nextStepId,
                    record.inputs(),
                    record.scope(),
                    mutableCheckpoint,
                    null,
                    null,
                    null);
            eventRepository.append(
                    profileId,
                    executionId,
                    ExecutionState.RUNNING,
                    "APPROVAL_APPROVED",
                    "Approval granted for step '" + approval.stepId() + "'.",
                    approval.stepId(),
                    Map.of("approvalId", approvalId));
        });

        ExecutionRecord resumed = requireExecution(profileId, executionId);
        if (async) {
            asyncExecutor.submit(() -> driveExecutionSafely(resumed, workflow));
            return toResponse(resumed);
        }
        ExecutionRecord finalState = driveExecution(resumed, workflow);
        return toResponse(finalState);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getExecutionPlan(String profileId, String executionId) {
        ExecutionRecord record = requireExecution(profileId, executionId);
        Optional<ExecutionApprovalRecord> pending =
                approvalRepository.findPendingByExecution(profileId, executionId);
        if (pending.isPresent()
                && pending.get().impact() != null
                && pending.get().impact().get("plan") instanceof Map<?, ?> planMap) {
            return (Map<String, Object>) planMap;
        }
        if (record.checkpoint().get("steps") instanceof Map<?, ?> steps) {
            for (Object val : steps.values()) {
                if (val instanceof Map<?, ?> stepMap
                        && stepMap.get("result") instanceof Map<?, ?> resMap
                        && resMap.containsKey("planId")
                        && resMap.containsKey("proposedTree")) {
                    return (Map<String, Object>) resMap;
                }
            }
        }
        throw new ResourceNotFoundException(
                "No organization plan was found for execution '" + executionId + "'.");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> refineExecutionPlan(
            String profileId, String executionId, String rawInstruction) {
        if (rawInstruction == null || rawInstruction.isBlank()) {
            throw new IllegalArgumentException("Refinement instruction is required.");
        }
        String instruction = rawInstruction.trim();
        if (instruction.length() > MAX_REFINEMENT_INSTRUCTION_CHARS) {
            throw new IllegalArgumentException(
                    "Refinement instruction must be at most "
                            + MAX_REFINEMENT_INSTRUCTION_CHARS
                            + " characters.");
        }

        ExecutionRecord record = requireExecution(profileId, executionId);
        if (record.state() != ExecutionState.AWAITING_APPROVAL) {
            throw new ConflictException(
                    "Plan refinement is only available while an execution is AWAITING_APPROVAL"
                            + " (current: "
                            + record.state()
                            + ").");
        }

        ExecutionApprovalRecord pending =
                approvalRepository
                        .findPendingByExecution(profileId, executionId)
                        .orElseThrow(() ->
                                new ConflictException(
                                        "No pending plan approval exists for execution '"
                                                + executionId
                                                + "'."));

        Map<String, Object> impact = pending.impact() == null ? Map.of() : pending.impact();
        if (!Boolean.TRUE.equals(impact.get("refinable"))
                || !(impact.get("plan") instanceof Map<?, ?>)) {
            throw new ConflictException(
                    "Execution '"
                            + executionId
                            + "' does not support conversational plan refinement.");
        }

        PlanRefinerPort refiner = planRefiners.get(record.workflowId());
        if (refiner == null) {
            throw new ConflictException(
                    "No plan refiner is registered for workflow '" + record.workflowId() + "'.");
        }

        int currentTurns = impact.get("turnCount") instanceof Number n ? n.intValue() : 0;
        if (currentTurns >= MAX_PLAN_REFINEMENT_TURNS) {
            throw new ConflictException(
                    "Maximum conversational refinement turns ("
                            + MAX_PLAN_REFINEMENT_TURNS
                            + ") reached for this execution. Approve the current plan or start a"
                            + " new run.");
        }

        Map<String, Object> checkpointCopy = copyCheckpoint(record.checkpoint());
        Map<String, Object> stepsMap = getMutableStepsMap(checkpointCopy);

        PlanRefinerPort.RefinementOutput refined =
                refiner.refine(
                        new PlanRefinerPort.RefinementInput(
                                profileId,
                                executionId,
                                pending.id(),
                                instruction,
                                record.inputs(),
                                stepsMap,
                                impact,
                                currentTurns + 1,
                                MAX_PLAN_REFINEMENT_TURNS));

        // Update both the pending approval impact AND checkpoint.steps.build_plan.result so the
        // deterministic apply_plan step executes the exact agreed folder structure on approval.
        Map<String, Object> buildPlanStep =
                stepsMap.get("build_plan") instanceof Map<?, ?> existingStep
                        ? new LinkedHashMap<>((Map<String, Object>) existingStep)
                        : new LinkedHashMap<>();
        buildPlanStep.put("result", refined.updatedPlan());
        stepsMap.put("build_plan", buildPlanStep);

        transactionTemplate.executeWithoutResult(status -> {
            approvalRepository.updatePendingImpact(
                    profileId, pending.id(), refined.updatedApprovalImpact());
            executionRepository.updateStateAndCheckpoint(
                    profileId,
                    executionId,
                    ExecutionState.AWAITING_APPROVAL,
                    record.currentStepId(),
                    record.inputs(),
                    record.scope(),
                    checkpointCopy,
                    record.summary(),
                    null,
                    null);
            eventRepository.append(
                    profileId,
                    executionId,
                    ExecutionState.AWAITING_APPROVAL,
                    "PLAN_REFINED",
                    refined.eventMessage(),
                    pending.stepId(),
                    refined.eventDetails());
        });

        return refined.responsePayload();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> refineExecutionReport(
            String profileId, String executionId, String rawInstruction) {
        if (rawInstruction == null || rawInstruction.isBlank()) {
            throw new IllegalArgumentException("Refinement instruction is required.");
        }
        String instruction = rawInstruction.trim();
        if (instruction.length() > MAX_REFINEMENT_INSTRUCTION_CHARS) {
            throw new IllegalArgumentException(
                    "Refinement instruction must be at most "
                            + MAX_REFINEMENT_INSTRUCTION_CHARS
                            + " characters.");
        }

        ExecutionRecord record = requireExecution(profileId, executionId);
        if (record.state() != ExecutionState.SUCCEEDED) {
            throw new ConflictException(
                    "Report refinement is only available after an execution has SUCCEEDED"
                            + " (current: "
                            + record.state()
                            + ").");
        }

        ReportRefinerPort refiner = reportRefiners.get(record.workflowId());
        if (refiner == null) {
            throw new ConflictException(
                    "No report refiner is registered for workflow '" + record.workflowId() + "'.");
        }

        Map<String, Object> summaryCopy =
                record.summary() == null
                        ? new LinkedHashMap<>()
                        : new LinkedHashMap<>(record.summary());
        Map<String, Object> currentReport =
                summaryCopy.get("comparisonReport") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();
        int currentTurns = currentReport.get("turnCount") instanceof Number n ? n.intValue() : 0;
        if (currentTurns >= MAX_REPORT_REFINEMENT_TURNS) {
            throw new ConflictException(
                    "Maximum follow-up refinement turns ("
                            + MAX_REPORT_REFINEMENT_TURNS
                            + ") reached for this comparison report.");
        }

        Map<String, Object> checkpointCopy = copyCheckpoint(record.checkpoint());
        Map<String, Object> stepsMap = getMutableStepsMap(checkpointCopy);

        ReportRefinerPort.ReportRefinementOutput refined =
                refiner.refine(
                        new ReportRefinerPort.ReportRefinementInput(
                                profileId,
                                executionId,
                                instruction,
                                record.inputs(),
                                stepsMap,
                                summaryCopy,
                                currentTurns + 1,
                                MAX_REPORT_REFINEMENT_TURNS));

        Map<String, Object> verifyStep =
                stepsMap.get("verify_and_sanitize") instanceof Map<?, ?> existingStep
                        ? new LinkedHashMap<>((Map<String, Object>) existingStep)
                        : new LinkedHashMap<>();
        verifyStep.put("result", refined.updatedReport());
        stepsMap.put("verify_and_sanitize", verifyStep);

        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    profileId,
                    executionId,
                    ExecutionState.SUCCEEDED,
                    record.currentStepId(),
                    record.inputs(),
                    record.scope(),
                    checkpointCopy,
                    refined.updatedSummary(),
                    null,
                    record.completedAt());
            eventRepository.append(
                    profileId,
                    executionId,
                    ExecutionState.SUCCEEDED,
                    "REPORT_REFINED",
                    refined.eventMessage(),
                    null,
                    refined.eventDetails());
        });

        return refined.updatedReport();
    }

    private void driveExecutionSafely(ExecutionRecord running, WorkflowPackage workflow) {
        try {
            driveExecution(running, workflow);
        } catch (RuntimeException ex) {
            log.warn("Asynchronous execution '{}' failed: {}", running.id(), ex.getMessage());
            executionRepository
                    .findById(running.profileId(), running.id())
                    .ifPresent(latest -> {
                        if (!latest.state().isTerminal()
                                && latest.state() != ExecutionState.PAUSED) {
                            failExecution(
                                    latest,
                                    ex instanceof CapabilityPolicyValidator.PolicyViolationException
                                            ? "POLICY_DENIED"
                                            : "INTERNAL_ERROR",
                                    ex.getMessage(),
                                    latest.currentStepId(),
                                    latest.inputs(),
                                    latest.scope(),
                                    latest.checkpoint());
                        }
                    });
        }
    }

    public List<ExecutionEventRecord> listEvents(
            String profileId, String executionId, long afterSequence) {
        requireExecution(profileId, executionId);
        return eventRepository.listAfterSequence(
                profileId, executionId, Math.max(0L, afterSequence));
    }

    public List<ActionJournalRecord> listJournal(String profileId, String executionId) {
        requireExecution(profileId, executionId);
        return journalRepository.listByExecution(profileId, executionId);
    }

    /**
     * Drives an execution in {@link ExecutionState#RUNNING} step-by-step until it reaches a
     * suspension point ({@code AWAITING_APPROVAL}, {@code AWAITING_PERMISSION}, {@code PAUSED}) or
     * a terminal state ({@code SUCCEEDED}, {@code FAILED}, {@code CANCELLED}).
     */
    private ExecutionRecord driveExecution(ExecutionRecord initial, WorkflowPackage workflow) {
        ControlSignal signal = new ControlSignal();
        activeSignals.put(initial.id(), signal);

        try {
            ExecutionRecord current = initial;
            Map<String, Object> checkpoint = copyCheckpoint(current.checkpoint());
            String stepId = current.currentStepId();

            while (stepId != null && !stepId.isBlank()) {
                if (signal.cancelRequested.get()) {
                    return cancelCommitted(current, "Execution cancelled at step boundary.");
                }
                if (signal.pauseRequested.get()) {
                    return pauseCommitted(current, stepId, checkpoint);
                }

                int executedSteps = getExecutedStepCount(checkpoint);
                if (executedSteps >= MAX_STEPS_PER_EXECUTION) {
                    return failExecution(
                            current,
                            "STEP_LIMIT_EXCEEDED",
                            "Execution exceeded maximum step limit ("
                                    + MAX_STEPS_PER_EXECUTION
                                    + ").",
                            stepId,
                            current.inputs(),
                            current.scope(),
                            checkpoint);
                }

                WorkflowStep step = findStep(workflow, stepId);
                if (step == null) {
                    return failExecution(
                            current,
                            "UNKNOWN_STEP",
                            "Workflow step '" + stepId + "' does not exist.",
                            stepId,
                            current.inputs(),
                            current.scope(),
                            checkpoint);
                }

                Map<String, Object> context = buildContext(current.inputs(), checkpoint);

                if (step.type() == StepType.TOOL) {
                    StepOutcome outcome =
                            executeToolStep(current, workflow, step, context, checkpoint, signal);
                    if (outcome.stoppedRecord() != null) {
                        return outcome.stoppedRecord();
                    }
                    stepId = outcome.nextStepId();
                    current = requireExecution(current.profileId(), current.id());
                } else if (step.type() == StepType.CONDITION) {
                    boolean matched =
                            templateResolver.evaluateCondition(step.expression(), context);
                    String nextStepId = matched ? step.onTrue() : step.onFalse();
                    Map<String, Object> condResult = new LinkedHashMap<>();
                    condResult.put("matched", matched);
                    if (nextStepId != null) {
                        condResult.put("nextStepId", nextStepId);
                    }
                    getMutableStepsMap(checkpoint).put(step.id(), condResult);
                    incrementExecutedStepCount(checkpoint);
                    current =
                            commitStepProgress(
                                    current,
                                    nextStepId,
                                    checkpoint,
                                    "CONDITION_EVALUATED",
                                    "Condition '" + step.id() + "' evaluated to " + matched + ".",
                                    step.id(),
                                    Map.of("matched", matched));
                    stepId = nextStepId;
                } else if (step.type() == StepType.APPROVAL) {
                    String resolvedPrompt = templateResolver.resolveString(step.prompt(), context);
                    Map<String, Object> impact = new LinkedHashMap<>();
                    impact.put("workflowId", workflow.id());
                    impact.put("stepId", step.id());
                    impact.put("stepName", step.name() == null ? step.id() : step.name());
                    impact.put("reversibility", workflow.reversibility().name());
                    if (step.impact() != null && !step.impact().isEmpty()) {
                        impact.putAll(templateResolver.resolveArguments(step.impact(), context));
                    }

                    String targetStepId = step.id();
                    ExecutionRecord currentSnap = current;
                    transactionTemplate.executeWithoutResult(status -> {
                        ExecutionApprovalRecord approval =
                                approvalRepository.createPending(
                                        currentSnap.profileId(),
                                        currentSnap.id(),
                                        targetStepId,
                                        resolvedPrompt,
                                        impact);
                        executionRepository.updateStateAndCheckpoint(
                                currentSnap.profileId(),
                                currentSnap.id(),
                                ExecutionState.AWAITING_APPROVAL,
                                targetStepId,
                                currentSnap.inputs(),
                                currentSnap.scope(),
                                checkpoint,
                                null,
                                null,
                                null);
                        eventRepository.append(
                                currentSnap.profileId(),
                                currentSnap.id(),
                                ExecutionState.AWAITING_APPROVAL,
                                "APPROVAL_REQUIRED",
                                resolvedPrompt,
                                targetStepId,
                                Map.of("approvalId", approval.id()));
                    });
                    return requireExecution(current.profileId(), current.id());
                } else if (step.type() == StepType.VERIFY) {
                    boolean passed = templateResolver.evaluateVerify(step.assertion(), context);
                    if (!passed) {
                        return failExecution(
                                current,
                                "VERIFICATION_FAILED",
                                "Verification failed for assertion on '"
                                        + step.assertion().path()
                                        + "' ("
                                        + step.assertion().operator()
                                        + ").",
                                step.id(),
                                current.inputs(),
                                current.scope(),
                                checkpoint);
                    }
                    getMutableStepsMap(checkpoint)
                            .put(
                                    step.id(),
                                    Map.of(
                                            "verified",
                                            true,
                                            "path",
                                            step.assertion().path(),
                                            "operator",
                                            step.assertion().operator()));
                    incrementExecutedStepCount(checkpoint);
                    String nextStepId = step.next();
                    current =
                            commitStepProgress(
                                    current,
                                    nextStepId,
                                    checkpoint,
                                    "VERIFICATION_PASSED",
                                    "Verification passed for step '" + step.id() + "'.",
                                    step.id(),
                                    Map.of("path", step.assertion().path()));
                    stepId = nextStepId;
                } else if (step.type() == StepType.LLM) {
                    StepOutcome outcome = executeLlmStep(current, step, context, checkpoint);
                    if (outcome.stoppedRecord() != null) {
                        return outcome.stoppedRecord();
                    }
                    stepId = outcome.nextStepId();
                    current = requireExecution(current.profileId(), current.id());
                }

                // Re-check cooperative signals immediately after each step commits.
                if (stepId != null && !stepId.isBlank()) {
                    if (signal.cancelRequested.get()) {
                        return cancelCommitted(
                                current, "Execution cancelled after step completion.");
                    }
                    if (signal.pauseRequested.get()) {
                        return pauseCommitted(current, stepId, checkpoint);
                    }
                }
            }

            // Reached end of workflow cleanly: SUCCEEDED.
            Instant completedAt = Instant.now();
            Map<String, Object> stepsCompleted = getMutableStepsMap(checkpoint);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("workflowId", workflow.id());
            summary.put("workflowVersion", workflow.version());
            summary.put("completedStepCount", getExecutedStepCount(checkpoint));
            summary.put("completedSteps", List.copyOf(stepsCompleted.keySet()));
            if (stepsCompleted.get("build_plan") instanceof Map<?, ?> planStep
                    && planStep.get("result") instanceof Map<?, ?> planMap) {
                if (planMap.get("summary") instanceof Map<?, ?> planSummary) {
                    summary.put("planSummary", planSummary);
                }
                if (planMap.get("skipped") instanceof List<?> planSkipped
                        && !planSkipped.isEmpty()) {
                    summary.put("planSkipped", planSkipped);
                }
                if (planMap.get("warnings") instanceof List<?> planWarnings
                        && !planWarnings.isEmpty()) {
                    summary.put("planWarnings", planWarnings);
                }
            }
            if (stepsCompleted.get("apply_plan") instanceof Map<?, ?> applyStep
                    && applyStep.get("result") instanceof Map<?, ?> applyResult) {
                summary.put("applyResult", applyResult);
            }
            if (stepsCompleted.get("analyze_folder") instanceof Map<?, ?> auditStep
                    && auditStep.get("result") instanceof Map<?, ?> auditReport) {
                summary.put("folderAuditReport", auditReport);
            }
            if (stepsCompleted.get("verify_ai_brief") instanceof Map<?, ?> briefStep
                    && briefStep.get("result") instanceof Map<?, ?> aiBrief) {
                summary.put("aiAuditBrief", aiBrief);
            }
            if (stepsCompleted.get("verify_and_sanitize") instanceof Map<?, ?> compareStep
                    && compareStep.get("result") instanceof Map<?, ?> comparisonReport) {
                summary.put("comparisonReport", comparisonReport);
            }

            ExecutionRecord finalSnap = current;
            transactionTemplate.executeWithoutResult(status -> {
                executionRepository.updateStateAndCheckpoint(
                        finalSnap.profileId(),
                        finalSnap.id(),
                        ExecutionState.SUCCEEDED,
                        null,
                        finalSnap.inputs(),
                        finalSnap.scope(),
                        checkpoint,
                        summary,
                        null,
                        completedAt);
                eventRepository.append(
                        finalSnap.profileId(),
                        finalSnap.id(),
                        ExecutionState.SUCCEEDED,
                        "EXECUTION_SUCCEEDED",
                        "Workflow '" + workflow.id() + "' completed successfully.",
                        null,
                        Map.of("completedStepCount", getExecutedStepCount(checkpoint)));
            });
            return requireExecution(current.profileId(), current.id());
        } finally {
            activeSignals.remove(initial.id());
        }
    }

    private StepOutcome executeLlmStep(
            ExecutionRecord current,
            WorkflowStep step,
            Map<String, Object> context,
            Map<String, Object> checkpoint) {
        String systemPrompt =
                step.systemPrompt() == null || step.systemPrompt().isBlank()
                        ? ""
                        : templateResolver.resolveString(step.systemPrompt(), context);
        String userTemplate =
                step.userPromptTemplate() != null && !step.userPromptTemplate().isBlank()
                        ? step.userPromptTemplate()
                        : step.prompt();
        String userPrompt = templateResolver.resolveString(userTemplate, context);

        double temperature = step.temperature() == null ? 0.1 : step.temperature();
        int maxTokens = step.maxOutputTokens() == null ? 2048 : step.maxOutputTokens();

        transactionTemplate.executeWithoutResult(status ->
                eventRepository.append(
                        current.profileId(),
                        current.id(),
                        ExecutionState.RUNNING,
                        "LLM_STEP_STARTED",
                        "Analyzing candidate documents with configured AI model for step '"
                                + step.id()
                                + "'.",
                        step.id(),
                        Map.of("stepId", step.id())));

        ModelResponse response;
        try {
            response =
                    modelGateway.generateStructured(
                            current.profileId(),
                            new ModelRequest(
                                    systemPrompt,
                                    userPrompt,
                                    step.outputSchema(),
                                    temperature,
                                    maxTokens,
                                    120));
        } catch (ModelGatewayException ex) {
            return StepOutcome.stopped(
                    failExecution(
                            current,
                            ex.errorCode().name(),
                            ex.getMessage(),
                            ex.recoveryHint(),
                            step.id(),
                            current.inputs(),
                            current.scope(),
                            checkpoint));
        }

        Map<String, Object> llmStepResult = new LinkedHashMap<>();
        llmStepResult.put("providerId", response.providerId());
        llmStepResult.put("modelId", response.modelId());
        llmStepResult.put("locality", response.locality().name());
        llmStepResult.put("structured", response.structuredJson());
        llmStepResult.put("latencyMs", response.latencyMs());
        if (response.inputTokens() != null) {
            llmStepResult.put("inputTokens", response.inputTokens());
        }
        if (response.outputTokens() != null) {
            llmStepResult.put("outputTokens", response.outputTokens());
        }

        getMutableStepsMap(checkpoint)
                .put(
                        step.id(),
                        Map.of(
                                "status",
                                "OK",
                                "providerId",
                                response.providerId(),
                                "modelId",
                                response.modelId(),
                                "result",
                                llmStepResult));
        incrementExecutedStepCount(checkpoint);

        String nextStepId = step.next();
        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("providerId", response.providerId());
        auditMeta.put("modelId", response.modelId());
        auditMeta.put("locality", response.locality().name());
        auditMeta.put("latencyMs", response.latencyMs());
        if (response.inputTokens() != null) {
            auditMeta.put("inputTokens", response.inputTokens());
        }
        if (response.outputTokens() != null) {
            auditMeta.put("outputTokens", response.outputTokens());
        }

        EffectClass effectClass =
                response.locality() == ModelLocality.CLOUD ? EffectClass.ACT : EffectClass.READ;
        ReversibilityClass reversibility =
                response.locality() == ModelLocality.CLOUD
                        ? ReversibilityClass.IRREVERSIBLE
                        : ReversibilityClass.REVERSIBLE;
        transactionTemplate.executeWithoutResult(status -> {
            journalRepository.record(
                    current.profileId(),
                    current.id(),
                    step.id(),
                    "model.structured_output@1",
                    effectClass,
                    reversibility,
                    auditMeta,
                    Map.of("structuredOutputValidated", true),
                    null);
            executionRepository.updateStateAndCheckpoint(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    nextStepId,
                    current.inputs(),
                    current.scope(),
                    checkpoint,
                    null,
                    null,
                    null);
            eventRepository.append(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    "LLM_STEP_COMPLETED",
                    "AI analysis completed via "
                            + response.providerId()
                            + " ("
                            + response.modelId()
                            + ") in "
                            + response.latencyMs()
                            + " ms.",
                    step.id(),
                    auditMeta);
        });

        return StepOutcome.continueTo(nextStepId);
    }

    private StepOutcome executeToolStep(
            ExecutionRecord current,
            WorkflowPackage workflow,
            WorkflowStep step,
            Map<String, Object> context,
            Map<String, Object> checkpoint,
            ControlSignal signal) {
        Map<String, Object> resolvedArgs =
                templateResolver.resolveArguments(step.arguments(), context);
        InteractionConstraints engineConstraints =
                buildEngineConstraints(workflow, current.inputs(), current.allowVisualControl());

        Optional<LocalCapabilityHandler> localHandler =
                localCapabilityRegistry.find(step.capabilityId());
        if (localHandler.isPresent()) {
            return executeLocalToolStep(
                    current,
                    workflow,
                    step,
                    localHandler.get(),
                    engineConstraints,
                    resolvedArgs,
                    checkpoint,
                    signal);
        }

        Optional<CapabilityDescriptor> descriptorOpt = resolveDescriptor(step.capabilityId());
        if (descriptorOpt.isEmpty()) {
            return StepOutcome.stopped(
                    failExecution(
                            current,
                            "CAPABILITY_NOT_FOUND",
                            "Capability '"
                                    + step.capabilityId()
                                    + "' is not registered in the native execution layer.",
                            step.id(),
                            current.inputs(),
                            current.scope(),
                            checkpoint));
        }

        CapabilityDescriptor descriptor = descriptorOpt.get();

        CapabilityInvokeResponse response;
        try {
            response =
                    executionEngine.executeStep(
                            current.id(),
                            descriptor,
                            workflow.requiredCapabilities(),
                            engineConstraints,
                            current.scope(),
                            resolvedArgs,
                            "Workflow " + workflow.id() + " step " + step.id(),
                            null);
        } catch (CapabilityPolicyValidator.PolicyViolationException ex) {
            failExecution(
                    current,
                    "POLICY_DENIED",
                    ex.getMessage(),
                    step.id(),
                    current.inputs(),
                    current.scope(),
                    checkpoint);
            throw ex;
        }

        if (!response.isSuccess()) {
            CapabilityError err = response.error();
            CapabilityErrorCode errCode =
                    err == null ? CapabilityErrorCode.INTERNAL_ERROR : err.code();
            String errMsg = err == null ? "Capability invocation failed." : err.message();

            if (errCode == CapabilityErrorCode.PERMISSION_DENIED) {
                Map<String, Object> errorPayload = new LinkedHashMap<>();
                errorPayload.put("code", errCode.name());
                errorPayload.put("message", errMsg);
                if (err != null && err.recoveryHint() != null) {
                    errorPayload.put("recoveryHint", err.recoveryHint());
                }
                transactionTemplate.executeWithoutResult(status -> {
                    executionRepository.updateStateAndCheckpoint(
                            current.profileId(),
                            current.id(),
                            ExecutionState.AWAITING_PERMISSION,
                            step.id(),
                            current.inputs(),
                            current.scope(),
                            checkpoint,
                            null,
                            errorPayload,
                            null);
                    eventRepository.append(
                            current.profileId(),
                            current.id(),
                            ExecutionState.AWAITING_PERMISSION,
                            "PERMISSION_REQUIRED",
                            errMsg,
                            step.id(),
                            Map.of("capabilityId", step.capabilityId()));
                });
                return StepOutcome.stopped(requireExecution(current.profileId(), current.id()));
            }

            if (errCode == CapabilityErrorCode.CONTROL_LOCK_INTERRUPTED) {
                transactionTemplate.executeWithoutResult(status -> {
                    executionRepository.updateStateAndCheckpoint(
                            current.profileId(),
                            current.id(),
                            ExecutionState.PAUSED,
                            step.id(),
                            current.inputs(),
                            current.scope(),
                            checkpoint,
                            null,
                            Map.of("code", errCode.name(), "message", errMsg),
                            null);
                    eventRepository.append(
                            current.profileId(),
                            current.id(),
                            ExecutionState.PAUSED,
                            "CONTROL_LOCK_INTERRUPTED",
                            "Execution paused because exclusive desktop control was"
                                    + " interrupted.",
                            step.id(),
                            Map.of("capabilityId", step.capabilityId()));
                });
                return StepOutcome.stopped(requireExecution(current.profileId(), current.id()));
            }

            return StepOutcome.stopped(
                    failExecution(
                            current,
                            errCode.name(),
                            errMsg,
                            step.id(),
                            current.inputs(),
                            current.scope(),
                            checkpoint));
        }

        // Tool succeeded: checkpoint untrusted data strictly as data, journal action, advance step.
        Map<String, Object> stepOut = new LinkedHashMap<>();
        stepOut.put("capabilityId", descriptor.id());
        stepOut.put("strategy", response.strategy().name());
        stepOut.put("untrustedData", response.untrustedData());
        stepOut.put("result", response.result() == null ? Map.of() : response.result());
        if (response.evidence() != null) {
            stepOut.put("evidence", response.evidence());
        }
        getMutableStepsMap(checkpoint).put(step.id(), stepOut);
        incrementExecutedStepCount(checkpoint);

        ReversibilityClass entryReversibility =
                descriptor.effectClass() == EffectClass.READ
                        ? ReversibilityClass.REVERSIBLE
                        : workflow.reversibility();
        Map<String, Object> sanitizedRequest = sanitizeMap(resolvedArgs);
        String nextStepId = step.next();

        transactionTemplate.executeWithoutResult(status -> {
            journalRepository.record(
                    current.profileId(),
                    current.id(),
                    step.id(),
                    descriptor.id(),
                    descriptor.effectClass(),
                    entryReversibility,
                    sanitizedRequest,
                    response.evidence(),
                    null);
            executionRepository.updateStateAndCheckpoint(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    nextStepId,
                    current.inputs(),
                    current.scope(),
                    checkpoint,
                    null,
                    null,
                    null);
            eventRepository.append(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    "STEP_COMPLETED",
                    "Completed step '" + step.id() + "' (" + descriptor.id() + ").",
                    step.id(),
                    Map.of(
                            "capabilityId",
                            descriptor.id(),
                            "strategy",
                            response.strategy().name(),
                            "durationMs",
                            response.durationMs()));
        });

        return StepOutcome.continueTo(nextStepId);
    }

    private StepOutcome executeLocalToolStep(
            ExecutionRecord current,
            WorkflowPackage workflow,
            WorkflowStep step,
            LocalCapabilityHandler handler,
            InteractionConstraints constraints,
            Map<String, Object> resolvedArgs,
            Map<String, Object> checkpoint,
            ControlSignal signal) {
        CapabilityDescriptor descriptor = handler.descriptor();
        try {
            policyValidator.validateInvocation(
                    descriptor, workflow.requiredCapabilities(), constraints, current.scope());
        } catch (CapabilityPolicyValidator.PolicyViolationException ex) {
            failExecution(
                    current,
                    "POLICY_DENIED",
                    ex.getMessage(),
                    step.id(),
                    current.inputs(),
                    current.scope(),
                    checkpoint);
            throw ex;
        }

        LocalCapabilityContext localCtx =
                new LocalCapabilityContext(
                        current.profileId(),
                        current.id(),
                        step.id(),
                        workflow,
                        constraints,
                        current.scope(),
                        current.inputs(),
                        checkpoint,
                        executionEngine,
                        journalRepository,
                        eventRepository,
                        signal.pauseRequested,
                        signal.cancelRequested);

        Map<String, Object> result;
        try {
            result = handler.execute(localCtx, resolvedArgs);
        } catch (CapabilityPolicyValidator.PolicyViolationException ex) {
            failExecution(
                    current,
                    "POLICY_DENIED",
                    ex.getMessage(),
                    step.id(),
                    current.inputs(),
                    current.scope(),
                    checkpoint);
            throw ex;
        } catch (RuntimeException ex) {
            return StepOutcome.stopped(
                    failExecution(
                            current,
                            "LOCAL_CAPABILITY_FAILED",
                            ex.getMessage(),
                            step.id(),
                            current.inputs(),
                            current.scope(),
                            checkpoint));
        }

        if (signal.cancelRequested.get()) {
            return StepOutcome.stopped(
                    cancelCommitted(
                            current, "Execution cancelled during step '" + step.id() + "'."));
        }
        if (signal.pauseRequested.get()) {
            return StepOutcome.stopped(pauseCommitted(current, step.id(), checkpoint));
        }

        Map<String, Object> stepOut = new LinkedHashMap<>();
        stepOut.put("capabilityId", descriptor.id());
        stepOut.put("strategy", descriptor.strategy().name());
        stepOut.put("untrustedData", false);
        stepOut.put("result", result == null ? Map.of() : result);
        getMutableStepsMap(checkpoint).put(step.id(), stepOut);
        incrementExecutedStepCount(checkpoint);

        String nextStepId = step.next();
        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    nextStepId,
                    current.inputs(),
                    current.scope(),
                    checkpoint,
                    null,
                    null,
                    null);
            eventRepository.append(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    "STEP_COMPLETED",
                    "Completed step '" + step.id() + "' (" + descriptor.id() + ").",
                    step.id(),
                    Map.of(
                            "capabilityId",
                            descriptor.id(),
                            "strategy",
                            descriptor.strategy().name()));
        });

        return StepOutcome.continueTo(nextStepId);
    }

    private Optional<CapabilityDescriptor> resolveDescriptor(String capabilityId) {
        if (nativeClient.isConfigured()) {
            try {
                List<CapabilityDescriptor> catalog = nativeClient.listCapabilities();
                for (CapabilityDescriptor desc : catalog) {
                    if (capabilityId.equals(desc.id())) {
                        return Optional.of(desc);
                    }
                }
                return Optional.empty();
            } catch (RuntimeException ex) {
                log.warn(
                        "Failed to query native capability catalog for '{}': {}",
                        capabilityId,
                        ex.getMessage());
            }
        }
        return Optional.of(inferFallbackDescriptor(capabilityId));
    }

    private static CapabilityDescriptor inferFallbackDescriptor(String capabilityId) {
        if (capabilityId.startsWith("native.fs.")) {
            EffectClass effect =
                    capabilityId.contains("write")
                                    || capabilityId.contains("move")
                                    || capabilityId.contains("mkdir")
                                    || capabilityId.contains("rmdir")
                                    || capabilityId.contains("trash")
                            ? EffectClass.WRITE
                            : EffectClass.READ;
            return new CapabilityDescriptor(
                    capabilityId, ExecutionStrategy.HEADLESS, false, effect, capabilityId);
        }
        if (capabilityId.startsWith("native.input.")) {
            return new CapabilityDescriptor(
                    capabilityId, ExecutionStrategy.VISUAL, true, EffectClass.ACT, capabilityId);
        }
        if (capabilityId.startsWith("native.ax.")) {
            EffectClass effect =
                    capabilityId.contains("inspect")
                                    || capabilityId.contains("tree")
                                    || capabilityId.contains("find")
                            ? EffectClass.READ
                            : EffectClass.ACT;
            return new CapabilityDescriptor(
                    capabilityId, ExecutionStrategy.ACCESSIBILITY, false, effect, capabilityId);
        }
        return new CapabilityDescriptor(
                capabilityId, ExecutionStrategy.OBSERVATION, false, EffectClass.READ, capabilityId);
    }

    private InvocationScope deriveExecutionScope(
            WorkflowPackage workflow,
            Map<String, Object> normalizedInputs,
            InvocationScope grantedScope) {
        InvocationScope safeGranted = grantedScope == null ? InvocationScope.empty() : grantedScope;
        List<String> inputPaths = extractInputPaths(workflow, normalizedInputs);

        List<String> effectivePaths;
        if (!inputPaths.isEmpty() && !safeGranted.allowedPaths().isEmpty()) {
            List<Path> grantedRoots =
                    safeGranted.allowedPaths().stream()
                            .map(p -> Path.of(p).toAbsolutePath().normalize())
                            .toList();
            for (String inputPath : inputPaths) {
                Path normalized = Path.of(inputPath).toAbsolutePath().normalize();
                boolean covered = grantedRoots.stream().anyMatch(normalized::startsWith);
                if (!covered) {
                    throw new CapabilityPolicyValidator.PolicyViolationException(
                            "Input path '"
                                    + inputPath
                                    + "' is outside the caller's grantedScope.allowedPaths.");
                }
            }
            effectivePaths = List.copyOf(inputPaths);
        } else if (!inputPaths.isEmpty()) {
            // Caller omitted grantedScope.allowedPaths: leave empty so filesystem policy denies it.
            effectivePaths = List.of();
        } else {
            effectivePaths = safeGranted.allowedPaths();
        }

        List<String> workflowBundles = workflow.interactionConstraints().allowedAppBundleIds();
        List<String> safeGrantedBundles =
                safeGranted.allowedAppBundleIds().stream()
                        .filter(b -> !WindowObservationPolicy.isHardExcludedBundle(b))
                        .toList();
        List<String> effectiveBundles =
                safeGrantedBundles.isEmpty() ? workflowBundles : safeGrantedBundles;

        return new InvocationScope(effectiveBundles, effectivePaths);
    }

    private InteractionConstraints buildEngineConstraints(
            WorkflowPackage workflow, Map<String, Object> inputs, boolean effectiveVisualControl) {
        List<String> allowedPaths = extractInputPaths(workflow, inputs);
        return new InteractionConstraints(
                workflow.interactionConstraints().allowedStrategies(),
                effectiveVisualControl,
                workflow.interactionConstraints().allowedAppBundleIds(),
                allowedPaths);
    }

    private static List<String> extractInputPaths(
            WorkflowPackage workflow, Map<String, Object> inputs) {
        List<String> paths = new ArrayList<>();
        for (String field : workflow.interactionConstraints().pathScopeInputFields()) {
            Object val = inputs.get(field);
            if (val instanceof String s && !s.isBlank()) {
                paths.add(s.trim());
            } else if (val instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof String s && !s.isBlank()) {
                        paths.add(s.trim());
                    }
                }
            }
        }
        return paths;
    }

    private ExecutionRecord commitStepProgress(
            ExecutionRecord current,
            String nextStepId,
            Map<String, Object> checkpoint,
            String eventType,
            String message,
            String stepId,
            Map<String, Object> payload) {
        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    nextStepId,
                    current.inputs(),
                    current.scope(),
                    checkpoint,
                    null,
                    null,
                    null);
            eventRepository.append(
                    current.profileId(),
                    current.id(),
                    ExecutionState.RUNNING,
                    eventType,
                    message,
                    stepId,
                    payload);
        });
        return requireExecution(current.profileId(), current.id());
    }

    private ExecutionRecord transitionSimple(
            ExecutionRecord record,
            ExecutionState targetState,
            String eventType,
            String message,
            String stepId,
            Map<String, Object> payload) {
        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    record.profileId(),
                    record.id(),
                    targetState,
                    record.currentStepId(),
                    record.inputs(),
                    record.scope(),
                    record.checkpoint(),
                    record.summary(),
                    record.error(),
                    record.completedAt());
            eventRepository.append(
                    record.profileId(),
                    record.id(),
                    targetState,
                    eventType,
                    message,
                    stepId,
                    payload);
        });
        return requireExecution(record.profileId(), record.id());
    }

    private ExecutionRecord pauseCommitted(
            ExecutionRecord current, String nextStepId, Map<String, Object> checkpoint) {
        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    current.profileId(),
                    current.id(),
                    ExecutionState.PAUSED,
                    nextStepId,
                    current.inputs(),
                    current.scope(),
                    checkpoint,
                    null,
                    null,
                    null);
            eventRepository.append(
                    current.profileId(),
                    current.id(),
                    ExecutionState.PAUSED,
                    "EXECUTION_PAUSED",
                    "Execution paused cleanly before step '" + nextStepId + "'.",
                    nextStepId,
                    Map.of());
        });
        return requireExecution(current.profileId(), current.id());
    }

    private ExecutionRecord cancelCommitted(ExecutionRecord current, String reason) {
        Instant completedAt = Instant.now();
        transactionTemplate.executeWithoutResult(status -> {
            approvalRepository
                    .findPendingByExecution(current.profileId(), current.id())
                    .ifPresent(pending ->
                            approvalRepository.decide(
                                    current.profileId(),
                                    pending.id(),
                                    ApprovalStatus.REJECTED,
                                    "Execution cancelled."));
            executionRepository.updateStateAndCheckpoint(
                    current.profileId(),
                    current.id(),
                    ExecutionState.CANCELLED,
                    current.currentStepId(),
                    current.inputs(),
                    current.scope(),
                    current.checkpoint(),
                    null,
                    Map.of("code", "CANCELLED", "message", reason),
                    completedAt);
            eventRepository.append(
                    current.profileId(),
                    current.id(),
                    ExecutionState.CANCELLED,
                    "EXECUTION_CANCELLED",
                    reason,
                    current.currentStepId(),
                    Map.of());
        });
        return requireExecution(current.profileId(), current.id());
    }

    private ExecutionRecord failExecution(
            ExecutionRecord current,
            String code,
            String message,
            String stepId,
            Map<String, Object> inputs,
            InvocationScope scope,
            Map<String, Object> checkpoint) {
        return failExecution(current, code, message, null, stepId, inputs, scope, checkpoint);
    }

    private ExecutionRecord failExecution(
            ExecutionRecord current,
            String code,
            String message,
            String recoveryHint,
            String stepId,
            Map<String, Object> inputs,
            InvocationScope scope,
            Map<String, Object> checkpoint) {
        Instant completedAt = Instant.now();
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message == null ? "Execution failed." : message);
        if (recoveryHint != null && !recoveryHint.isBlank()) {
            error.put("recoveryHint", recoveryHint);
        }
        transactionTemplate.executeWithoutResult(status -> {
            executionRepository.updateStateAndCheckpoint(
                    current.profileId(),
                    current.id(),
                    ExecutionState.FAILED,
                    stepId,
                    inputs,
                    scope,
                    checkpoint,
                    null,
                    error,
                    completedAt);
            eventRepository.append(
                    current.profileId(),
                    current.id(),
                    ExecutionState.FAILED,
                    "EXECUTION_FAILED",
                    message == null ? "Execution failed." : message,
                    stepId,
                    Map.of("code", code));
        });
        return requireExecution(current.profileId(), current.id());
    }

    private ExecutionRecord requireExecution(String profileId, String executionId) {
        return executionRepository
                .findById(profileId, executionId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Execution '" + executionId + "' was not found."));
    }

    private ExecutionResponse toResponse(ExecutionRecord record) {
        ExecutionApprovalRecord pending =
                record.state() == ExecutionState.AWAITING_APPROVAL
                        ? approvalRepository
                                .findPendingByExecution(record.profileId(), record.id())
                                .orElse(null)
                        : null;
        return ExecutionResponse.from(record, pending);
    }

    private static WorkflowStep findStep(WorkflowPackage workflow, String stepId) {
        for (WorkflowStep step : workflow.steps()) {
            if (step.id().equals(stepId)) {
                return step;
            }
        }
        return null;
    }

    private static Map<String, Object> buildContext(
            Map<String, Object> inputs, Map<String, Object> checkpoint) {
        Map<String, Object> ctx = new LinkedHashMap<>();
        ctx.put("inputs", inputs == null ? Map.of() : inputs);
        ctx.put("steps", getMutableStepsMap(checkpoint));
        return ctx;
    }

    private static Map<String, Object> copyCheckpoint(Map<String, Object> existing) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (existing != null) {
            copy.putAll(existing);
        }
        Object rawSteps = copy.get("steps");
        Map<String, Object> stepsCopy = new LinkedHashMap<>();
        if (rawSteps instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                stepsCopy.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        copy.put("steps", stepsCopy);
        copy.putIfAbsent("executedStepCount", 0);
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> getMutableStepsMap(Map<String, Object> checkpoint) {
        Object steps = checkpoint.get("steps");
        if (steps instanceof Map<?, ?>) {
            return (Map<String, Object>) steps;
        }
        Map<String, Object> fresh = new LinkedHashMap<>();
        checkpoint.put("steps", fresh);
        return fresh;
    }

    private static int getExecutedStepCount(Map<String, Object> checkpoint) {
        Object count = checkpoint.get("executedStepCount");
        if (count instanceof Number n) {
            return n.intValue();
        }
        return 0;
    }

    private static void incrementExecutedStepCount(Map<String, Object> checkpoint) {
        checkpoint.put("executedStepCount", getExecutedStepCount(checkpoint) + 1);
    }

    private static Map<String, Object> sanitizeMap(Map<String, Object> input) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : input.entrySet()) {
            String keyLower = entry.getKey().toLowerCase(Locale.ROOT);
            if (keyLower.contains("password")
                    || keyLower.contains("secret")
                    || keyLower.contains("token")
                    || keyLower.contains("apikey")
                    || keyLower.contains("api_key")) {
                sanitized.put(entry.getKey(), "[REDACTED]");
            } else {
                sanitized.put(entry.getKey(), entry.getValue());
            }
        }
        return sanitized;
    }

    private static final class ControlSignal {
        private final AtomicBoolean pauseRequested = new AtomicBoolean(false);
        private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    }

    private record StepOutcome(String nextStepId, ExecutionRecord stoppedRecord) {
        static StepOutcome continueTo(String nextStepId) {
            return new StepOutcome(nextStepId, null);
        }

        static StepOutcome stopped(ExecutionRecord record) {
            return new StepOutcome(null, record);
        }
    }
}
