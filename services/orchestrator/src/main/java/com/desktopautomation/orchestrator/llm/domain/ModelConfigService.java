package com.desktopautomation.orchestrator.llm.domain;

import com.desktopautomation.orchestrator.llm.api.ModelConfigResponse;
import com.desktopautomation.orchestrator.llm.api.SaveModelConfigRequest;
import com.desktopautomation.orchestrator.llm.persistence.ModelProviderConfigRecord;
import com.desktopautomation.orchestrator.llm.persistence.ModelProviderConfigRepository;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Manages profile-scoped AI provider configurations and enforces cloud privacy consent. */
@Service
public class ModelConfigService {

    private final ModelCatalog catalog;
    private final ModelProviderConfigRepository repository;
    private final SecretResolverPort secretResolver;
    private final TransactionTemplate transactionTemplate;

    public ModelConfigService(
            ModelCatalog catalog,
            ModelProviderConfigRepository repository,
            SecretResolverPort secretResolver,
            TransactionTemplate transactionTemplate) {
        this.catalog = catalog;
        this.repository = repository;
        this.secretResolver = secretResolver;
        this.transactionTemplate = transactionTemplate;
    }

    public List<ProviderDescriptor> listCatalog() {
        return catalog.listProviders();
    }

    public ModelConfigResponse getConfig(String profileId) {
        List<ModelProviderConfigRecord> records = repository.findAllByProfile(profileId);
        List<String> secretRefs =
                records.stream()
                        .map(ModelProviderConfigRecord::secretRef)
                        .filter(ref -> ref != null && !ref.isBlank())
                        .toList();
        Map<String, Boolean> keyStatuses = secretResolver.checkSecretStatuses(secretRefs);

        List<ModelConfigResponse.ConfiguredProviderSummary> summaries =
                records.stream().map(r -> toSummary(r, keyStatuses)).toList();
        ModelConfigResponse.ConfiguredProviderSummary active =
                summaries.stream()
                        .filter(ModelConfigResponse.ConfiguredProviderSummary::active)
                        .findFirst()
                        .orElse(null);

        return new ModelConfigResponse(active, summaries);
    }

    public Optional<ModelProviderConfigRecord> findActiveRecord(String profileId) {
        return repository.findActiveByProfile(profileId);
    }

    public Optional<ModelProviderConfigRecord> findProviderRecord(
            String profileId, String providerId) {
        return repository.findByProfileAndProvider(profileId, providerId);
    }

    public ModelConfigResponse saveConfig(String profileId, SaveModelConfigRequest request) {
        if (request == null || request.providerId() == null || request.providerId().isBlank()) {
            throw new IllegalArgumentException("providerId is required.");
        }
        String providerId = request.providerId().trim().toLowerCase();
        ProviderDescriptor provider =
                catalog.findProvider(providerId)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Unsupported model provider: '" + providerId + "'."));

        if (request.modelId() == null || request.modelId().isBlank()) {
            throw new IllegalArgumentException("modelId is required.");
        }
        String modelId = request.modelId().trim();
        if (modelId.length() > 128) {
            throw new IllegalArgumentException("modelId must be at most 128 characters.");
        }

        String normalizedBaseUrl = normalizeBaseUrl(request.baseUrl(), provider);
        Optional<ModelProviderConfigRecord> existing =
                repository.findByProfileAndProvider(profileId, providerId);

        Instant now = Instant.now();
        Instant existingConsent =
                existing.map(ModelProviderConfigRecord::privacyAcknowledgedAt).orElse(null);
        Instant effectiveConsent = request.privacyAcknowledged() ? now : existingConsent;

        if (provider.locality() == ModelLocality.CLOUD
                && request.activate()
                && effectiveConsent == null) {
            throw new IllegalArgumentException(
                    "Outbound cloud privacy disclosure consent is required before activating '"
                            + provider.displayName()
                            + "'.");
        }

        String secretRef =
                provider.requiresApiKey() ? canonicalSecretRef(profileId, providerId) : null;
        String id =
                existing.map(ModelProviderConfigRecord::id).orElse(UUID.randomUUID().toString());
        Instant createdAt = existing.map(ModelProviderConfigRecord::createdAt).orElse(now);

        ModelProviderConfigRecord record =
                new ModelProviderConfigRecord(
                        id,
                        profileId,
                        providerId,
                        modelId,
                        normalizedBaseUrl,
                        secretRef,
                        request.activate(),
                        effectiveConsent,
                        createdAt,
                        now);

        transactionTemplate.executeWithoutResult(status -> {
            if (request.activate()) {
                repository.deactivateAllForProfile(profileId, now);
            }
            repository.upsert(record);
        });

        return getConfig(profileId);
    }

    public ModelConfigResponse deleteConfig(String profileId, String providerId) {
        if (providerId == null || providerId.isBlank()) {
            throw new IllegalArgumentException("providerId is required.");
        }
        repository.deleteByProfileAndProvider(profileId, providerId.trim().toLowerCase());
        return getConfig(profileId);
    }

    public static String canonicalSecretRef(String profileId, String providerId) {
        return "llm.provider." + profileId + "." + providerId;
    }

    private ModelConfigResponse.ConfiguredProviderSummary toSummary(
            ModelProviderConfigRecord record, Map<String, Boolean> keyStatuses) {
        ProviderDescriptor provider = catalog.findProvider(record.providerId()).orElse(null);
        ModelLocality locality = provider == null ? ModelLocality.CLOUD : provider.locality();
        boolean requiresKey = provider == null || provider.requiresApiKey();
        String displayName = provider == null ? record.providerId() : provider.displayName();
        boolean hasKey =
                !requiresKey
                        || (record.secretRef() != null
                                && Boolean.TRUE.equals(keyStatuses.get(record.secretRef())));

        return new ModelConfigResponse.ConfiguredProviderSummary(
                record.providerId(),
                displayName,
                record.modelId(),
                locality,
                record.baseUrl(),
                requiresKey,
                hasKey,
                record.active(),
                record.privacyAcknowledgedAt() != null || locality == ModelLocality.LOCAL,
                record.privacyAcknowledgedAt(),
                record.updatedAt());
    }

    private static String normalizeBaseUrl(String rawBaseUrl, ProviderDescriptor provider) {
        String candidate =
                rawBaseUrl == null || rawBaseUrl.isBlank()
                        ? provider.defaultBaseUrl()
                        : rawBaseUrl.trim();
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(candidate);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid provider baseUrl: " + candidate);
        }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IllegalArgumentException("Provider baseUrl must use http or https.");
        }
        if (provider.locality() == ModelLocality.LOCAL) {
            String host = uri.getHost();
            if (!"127.0.0.1".equals(host) && !"localhost".equalsIgnoreCase(host)) {
                throw new IllegalArgumentException(
                        "Local provider baseUrl must target loopback (127.0.0.1 or localhost).");
            }
        }
        return candidate;
    }
}
