package com.desktopautomation.orchestrator.workflow.domain;

import com.desktopautomation.orchestrator.platform.web.ResourceNotFoundException;
import com.desktopautomation.orchestrator.workflow.api.WorkflowSummaryResponse;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import com.desktopautomation.orchestrator.workflow.persistence.WorkflowRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** Application service for discovering indexed workflows within a profile tenant. */
@Service
public class WorkflowCatalogService {

    private final WorkflowRepository workflowRepository;

    public WorkflowCatalogService(WorkflowRepository workflowRepository) {
        this.workflowRepository = workflowRepository;
    }

    public List<WorkflowSummaryResponse> listWorkflows(String profileId) {
        return workflowRepository.findVisibleForProfile(profileId).stream()
                .map(WorkflowSummaryResponse::from)
                .toList();
    }

    public WorkflowPackage getWorkflow(String profileId, String workflowId, String version) {
        return workflowRepository
                .findByIdForProfile(profileId, workflowId, version)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Workflow '" + workflowId + "' was not found."));
    }
}
