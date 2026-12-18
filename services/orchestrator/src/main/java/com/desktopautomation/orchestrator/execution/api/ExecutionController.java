package com.desktopautomation.orchestrator.execution.api;

import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.domain.RollbackService;
import com.desktopautomation.orchestrator.execution.domain.WorkflowRuntimeService;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRecord;
import com.desktopautomation.orchestrator.platform.profile.ProfileResolver;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Client-agnostic REST API for starting, controlling, observing, and undoing executions. */
@RestController
@RequestMapping("/api/v1/executions")
public class ExecutionController {

    private final WorkflowRuntimeService runtimeService;
    private final RollbackService rollbackService;
    private final ProfileResolver profileResolver;

    public ExecutionController(
            WorkflowRuntimeService runtimeService,
            RollbackService rollbackService,
            ProfileResolver profileResolver) {
        this.runtimeService = runtimeService;
        this.rollbackService = rollbackService;
        this.profileResolver = profileResolver;
    }

    @PostMapping
    public ResponseEntity<ExecutionResponse> startExecution(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @RequestParam(defaultValue = "false") boolean async,
            @RequestBody StartExecutionRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        ExecutionResponse response = runtimeService.startExecution(profileId, request, async);
        HttpStatus status = async ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping
    public List<ExecutionResponse> listExecutions(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @RequestParam(required = false) ExecutionState state,
            @RequestParam(required = false) String workflowId,
            @RequestParam(defaultValue = "50") int limit) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.listExecutions(profileId, state, workflowId, limit);
    }

    @GetMapping("/{id}")
    public ExecutionResponse getExecution(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.getExecution(profileId, id);
    }

    @GetMapping("/{id}/plan")
    public Map<String, Object> getExecutionPlan(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.getExecutionPlan(profileId, id);
    }

    @PostMapping("/{id}/plan/refine")
    public Map<String, Object> refineExecutionPlan(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id,
            @RequestBody RefinePlanRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        String instruction = request == null ? null : request.instruction();
        return runtimeService.refineExecutionPlan(profileId, id, instruction);
    }

    @PostMapping("/{id}/report/refine")
    public Map<String, Object> refineExecutionReport(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id,
            @RequestBody RefinePlanRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        String instruction = request == null ? null : request.instruction();
        return runtimeService.refineExecutionReport(profileId, id, instruction);
    }

    @PostMapping("/{id}/pause")
    public ExecutionResponse pauseExecution(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.pauseExecution(profileId, id);
    }

    @PostMapping("/{id}/resume")
    public ExecutionResponse resumeExecution(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.resumeExecution(profileId, id);
    }

    @PostMapping("/{id}/cancel")
    public ExecutionResponse cancelExecution(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.cancelExecution(profileId, id);
    }

    @PostMapping("/{id}/approvals/{approvalId}")
    public ExecutionResponse decideApproval(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id,
            @PathVariable String approvalId,
            @RequestParam(defaultValue = "false") boolean async,
            @RequestBody ApprovalDecisionRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.decideApproval(profileId, id, approvalId, request, async);
    }

    @PostMapping("/{id}/undo")
    public ExecutionResponse undoExecution(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return rollbackService.undoExecution(profileId, id);
    }

    @GetMapping("/{id}/events")
    public List<ExecutionEventRecord> listEvents(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id,
            @RequestParam(defaultValue = "0") long afterSequence) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.listEvents(profileId, id, afterSequence);
    }

    @GetMapping("/{id}/journal")
    public List<ActionJournalRecord> listJournal(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return runtimeService.listJournal(profileId, id);
    }
}
