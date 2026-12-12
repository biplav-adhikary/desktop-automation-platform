package com.desktopautomation.orchestrator.workflow.api;

import com.desktopautomation.orchestrator.platform.profile.ProfileResolver;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowCatalogService;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Thin client-agnostic REST controller for workflow catalog discovery. */
@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowController {

    private final ProfileResolver profileResolver;
    private final WorkflowCatalogService catalogService;

    public WorkflowController(
            ProfileResolver profileResolver, WorkflowCatalogService catalogService) {
        this.profileResolver = profileResolver;
        this.catalogService = catalogService;
    }

    @GetMapping
    public List<WorkflowSummaryResponse> list(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return catalogService.listWorkflows(profileId);
    }

    @GetMapping("/{id}")
    public WorkflowPackage detail(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String id,
            @RequestParam(required = false) String version) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return catalogService.getWorkflow(profileId, id, version);
    }
}
