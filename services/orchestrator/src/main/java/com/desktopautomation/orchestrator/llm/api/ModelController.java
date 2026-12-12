package com.desktopautomation.orchestrator.llm.api;

import com.desktopautomation.orchestrator.llm.domain.ModelConfigService;
import com.desktopautomation.orchestrator.llm.domain.ModelConnectionTestResult;
import com.desktopautomation.orchestrator.llm.domain.ModelGateway;
import com.desktopautomation.orchestrator.llm.domain.ProviderDescriptor;
import com.desktopautomation.orchestrator.platform.profile.ProfileResolver;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Client-agnostic REST API for discovering, configuring, and testing AI model providers. */
@RestController
@RequestMapping("/api/v1/models")
public class ModelController {

    private final ModelConfigService configService;
    private final ModelGateway modelGateway;
    private final ProfileResolver profileResolver;

    public ModelController(
            ModelConfigService configService,
            ModelGateway modelGateway,
            ProfileResolver profileResolver) {
        this.configService = configService;
        this.modelGateway = modelGateway;
        this.profileResolver = profileResolver;
    }

    @GetMapping("/catalog")
    public List<ProviderDescriptor> listCatalog() {
        return configService.listCatalog();
    }

    @GetMapping("/config")
    public ModelConfigResponse getConfig(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return configService.getConfig(profileId);
    }

    @PutMapping("/config")
    public ModelConfigResponse saveConfig(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @RequestBody SaveModelConfigRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return configService.saveConfig(profileId, request);
    }

    @DeleteMapping("/config/{providerId}")
    public ModelConfigResponse deleteConfig(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String providerId) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return configService.deleteConfig(profileId, providerId);
    }

    @PostMapping("/keys")
    public ModelConfigResponse registerApiKey(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @RequestBody RegisterApiKeyRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return configService.registerApiKey(profileId, request);
    }

    @PatchMapping("/keys/{keyId}")
    public ModelConfigResponse renameApiKey(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String keyId,
            @RequestBody RenameApiKeyRequest request) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return configService.renameApiKey(
                profileId, keyId, request == null ? null : request.label());
    }

    @PostMapping("/keys/{keyId}/default")
    public ModelConfigResponse setDefaultApiKey(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String keyId) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return configService.setDefaultApiKey(profileId, keyId);
    }

    @DeleteMapping("/keys/{keyId}")
    public DeleteApiKeyResponse deleteApiKey(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @PathVariable String keyId) {
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return configService.deleteApiKey(profileId, keyId);
    }

    @PostMapping("/test")
    public ModelConnectionTestResult testConnection(
            @RequestHeader(value = ProfileResolver.PROFILE_ID_HEADER, required = false)
                    String profileHeader,
            @RequestBody TestModelConnectionRequest request) {
        if (request == null || request.providerId() == null || request.providerId().isBlank()) {
            throw new IllegalArgumentException("providerId is required.");
        }
        String profileId = profileResolver.resolveProfileId(profileHeader);
        return modelGateway.testConnection(
                profileId, request.providerId(), request.modelId(), request.baseUrl());
    }
}
