package com.desktopautomation.orchestrator.llm.domain;

import com.desktopautomation.orchestrator.llm.api.DeleteApiKeyResponse;
import com.desktopautomation.orchestrator.llm.api.ModelConfigResponse;
import com.desktopautomation.orchestrator.llm.api.RegisterApiKeyRequest;
import com.desktopautomation.orchestrator.llm.api.SaveModelConfigRequest;
import com.desktopautomation.orchestrator.llm.persistence.ModelApiKeyRecord;
import com.desktopautomation.orchestrator.llm.persistence.ModelApiKeyRepository;
import com.desktopautomation.orchestrator.llm.persistence.ModelProviderConfigRecord;
import com.desktopautomation.orchestrator.llm.persistence.ModelProviderConfigRepository;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Manages profile-scoped AI provider configurations, user-named API key metadata, and cloud privacy
 * consent.
 *
 * <p>Spec 0008 invariant: {@link #getConfig(String)} reads purely from SQLite metadata and NEVER
 * touches the OS Keychain during app boot, Settings load, or workflow browsing.
 */
@Service
public class ModelConfigService {

    private static final Pattern VALID_SECRET_REF =
            Pattern.compile(
                    "^llm\\.(?:key\\.[a-z0-9_-]{1,32}\\.[a-z0-9_-]{1,48}"
                            + "|provider\\.[a-z0-9_-]{1,32}\\.[a-z0-9_-]{1,32})$");

    private final ModelCatalog catalog;
    private final ModelProviderConfigRepository repository;
    private final ModelApiKeyRepository apiKeyRepository;
    private final TransactionTemplate transactionTemplate;

    public ModelConfigService(
            ModelCatalog catalog,
            ModelProviderConfigRepository repository,
            ModelApiKeyRepository apiKeyRepository,
            TransactionTemplate transactionTemplate) {
        this.catalog = catalog;
        this.repository = repository;
        this.apiKeyRepository = apiKeyRepository;
        this.transactionTemplate = transactionTemplate;
    }

    public List<ProviderDescriptor> listCatalog() {
        return catalog.listProviders();
    }

    public ModelConfigResponse getConfig(String profileId) {
        List<ModelProviderConfigRecord> records = repository.findAllByProfile(profileId);
        List<ModelApiKeyRecord> allKeyRecords = apiKeyRepository.findAllByProfile(profileId);

        List<ModelConfigResponse.ApiKeySummary> allKeySummaries =
                allKeyRecords.stream().map(this::toKeySummary).toList();
        Map<String, List<ModelConfigResponse.ApiKeySummary>> keysByProvider =
                allKeySummaries.stream()
                        .collect(
                                Collectors.groupingBy(
                                        ModelConfigResponse.ApiKeySummary::providerId));

        List<ModelConfigResponse.ConfiguredProviderSummary> summaries =
                records.stream()
                        .map(r ->
                                toSummary(
                                        r, keysByProvider.getOrDefault(r.providerId(), List.of())))
                        .toList();
        ModelConfigResponse.ConfiguredProviderSummary active =
                summaries.stream()
                        .filter(ModelConfigResponse.ConfiguredProviderSummary::active)
                        .findFirst()
                        .orElse(null);

        return new ModelConfigResponse(active, summaries, allKeySummaries);
    }

    public Optional<ModelProviderConfigRecord> findActiveRecord(String profileId) {
        return repository.findActiveByProfile(profileId);
    }

    public Optional<ModelProviderConfigRecord> findProviderRecord(
            String profileId, String providerId) {
        return repository.findByProfileAndProvider(profileId, providerId);
    }

    /**
     * Resolves the active non-secret Keychain reference for a provider: prefers the persisted
     * default named API key in {@code model_api_keys}, falling back to any legacy {@code
     * model_provider_configs.secret_ref}.
     */
    public Optional<String> resolveEffectiveSecretRef(String profileId, String providerId) {
        Optional<ModelApiKeyRecord> defaultKey =
                apiKeyRepository.findDefaultByProfileAndProvider(profileId, providerId);
        if (defaultKey.isPresent()) {
            return Optional.of(defaultKey.get().secretRef());
        }
        List<ModelApiKeyRecord> providerKeys =
                apiKeyRepository.findByProfileAndProvider(profileId, providerId);
        if (!providerKeys.isEmpty()) {
            return Optional.of(providerKeys.getFirst().secretRef());
        }
        return repository
                .findByProfileAndProvider(profileId, providerId)
                .map(ModelProviderConfigRecord::secretRef)
                .filter(ref -> ref != null && !ref.isBlank());
    }

    public ModelConfigResponse registerApiKey(String profileId, RegisterApiKeyRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("API key registration payload is required.");
        }
        String providerId = normalizeRequiredProvider(request.providerId());
        ProviderDescriptor provider = requireProvider(providerId);
        if (!provider.requiresApiKey()) {
            throw new IllegalArgumentException(
                    "Provider '" + provider.displayName() + "' does not require an API key.");
        }

        String keyId =
                request.id() == null || request.id().isBlank()
                        ? "key_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                        : request.id().trim().toLowerCase(Locale.ROOT);
        if (keyId.length() > 48 || !keyId.matches("^[a-z0-9_-]+$")) {
            throw new IllegalArgumentException("Invalid API key id.");
        }

        String label = validateLabel(request.label());
        String secretRef = request.secretRef() == null ? "" : request.secretRef().trim();
        if (!VALID_SECRET_REF.matcher(secretRef).matches()) {
            throw new IllegalArgumentException("Invalid Keychain secret reference.");
        }

        String keyHint =
                request.keyHint() == null || request.keyHint().isBlank()
                        ? "Keychain"
                        : request.keyHint().trim();
        if (keyHint.length() > 32) {
            keyHint = keyHint.substring(0, 32);
        }

        Instant now = Instant.now();
        List<ModelApiKeyRecord> existingForProvider =
                apiKeyRepository.findByProfileAndProvider(profileId, providerId);
        boolean effectiveDefault = request.makeDefault() || existingForProvider.isEmpty();

        ModelApiKeyRecord record =
                new ModelApiKeyRecord(
                        keyId,
                        profileId,
                        providerId,
                        label,
                        secretRef,
                        keyHint,
                        effectiveDefault,
                        now,
                        now);

        transactionTemplate.executeWithoutResult(status -> {
            if (effectiveDefault) {
                apiKeyRepository.clearDefaultForProvider(profileId, providerId, now);
            }
            apiKeyRepository.insert(record);
            if (effectiveDefault) {
                repository.updateSecretRef(profileId, providerId, secretRef, now);
            }
        });

        return getConfig(profileId);
    }

    public ModelConfigResponse renameApiKey(String profileId, String keyId, String rawLabel) {
        String label = validateLabel(rawLabel);
        ModelApiKeyRecord existing =
                apiKeyRepository
                        .findByProfileAndId(profileId, keyId)
                        .orElseThrow(
                                () -> new NoSuchElementException("API key not found: " + keyId));
        apiKeyRepository.renameLabel(profileId, existing.id(), label, Instant.now());
        return getConfig(profileId);
    }

    public ModelConfigResponse setDefaultApiKey(String profileId, String keyId) {
        ModelApiKeyRecord target =
                apiKeyRepository
                        .findByProfileAndId(profileId, keyId)
                        .orElseThrow(
                                () -> new NoSuchElementException("API key not found: " + keyId));
        Instant now = Instant.now();
        transactionTemplate.executeWithoutResult(status -> {
            apiKeyRepository.clearDefaultForProvider(profileId, target.providerId(), now);
            apiKeyRepository.setDefault(profileId, target.id(), now);
            repository.updateSecretRef(profileId, target.providerId(), target.secretRef(), now);
        });
        return getConfig(profileId);
    }

    public DeleteApiKeyResponse deleteApiKey(String profileId, String keyId) {
        ModelApiKeyRecord target =
                apiKeyRepository
                        .findByProfileAndId(profileId, keyId)
                        .orElseThrow(
                                () -> new NoSuchElementException("API key not found: " + keyId));
        Instant now = Instant.now();

        transactionTemplate.executeWithoutResult(status -> {
            apiKeyRepository.deleteByProfileAndId(profileId, target.id());
            if (target.isDefault()) {
                List<ModelApiKeyRecord> remaining =
                        apiKeyRepository.findByProfileAndProvider(profileId, target.providerId());
                if (!remaining.isEmpty()) {
                    ModelApiKeyRecord promoted = remaining.getFirst();
                    apiKeyRepository.setDefault(profileId, promoted.id(), now);
                    repository.updateSecretRef(
                            profileId, target.providerId(), promoted.secretRef(), now);
                } else {
                    repository.updateSecretRef(profileId, target.providerId(), null, now);
                }
            }
        });

        return new DeleteApiKeyResponse(target.id(), target.secretRef(), getConfig(profileId));
    }

    public ModelConfigResponse saveConfig(String profileId, SaveModelConfigRequest request) {
        if (request == null || request.providerId() == null || request.providerId().isBlank()) {
            throw new IllegalArgumentException("providerId is required.");
        }
        String providerId = normalizeRequiredProvider(request.providerId());
        ProviderDescriptor provider = requireProvider(providerId);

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

        String secretRef = null;
        if (provider.requiresApiKey()) {
            secretRef = resolveEffectiveSecretRef(profileId, providerId).orElse(null);
        }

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
        repository.deleteByProfileAndProvider(
                profileId, providerId.trim().toLowerCase(Locale.ROOT));
        return getConfig(profileId);
    }

    public static String canonicalSecretRef(String profileId, String providerId) {
        return "llm.provider." + profileId + "." + providerId;
    }

    private ModelConfigResponse.ApiKeySummary toKeySummary(ModelApiKeyRecord record) {
        return new ModelConfigResponse.ApiKeySummary(
                record.id(),
                record.providerId(),
                record.label(),
                record.keyHint(),
                record.secretRef(),
                record.isDefault(),
                record.createdAt(),
                record.updatedAt());
    }

    private ModelConfigResponse.ConfiguredProviderSummary toSummary(
            ModelProviderConfigRecord record,
            List<ModelConfigResponse.ApiKeySummary> providerKeys) {
        ProviderDescriptor provider = catalog.findProvider(record.providerId()).orElse(null);
        ModelLocality locality = provider == null ? ModelLocality.CLOUD : provider.locality();
        boolean requiresKey = provider == null || provider.requiresApiKey();
        String displayName = provider == null ? record.providerId() : provider.displayName();

        ModelConfigResponse.ApiKeySummary defaultKey =
                providerKeys.stream()
                        .filter(ModelConfigResponse.ApiKeySummary::isDefault)
                        .findFirst()
                        .orElse(providerKeys.isEmpty() ? null : providerKeys.getFirst());

        String effectiveSecretRef =
                defaultKey != null
                        ? defaultKey.secretRef()
                        : (record.secretRef() != null && !record.secretRef().isBlank()
                                ? record.secretRef()
                                : null);
        boolean hasKey = !requiresKey || effectiveSecretRef != null;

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
                record.updatedAt(),
                defaultKey != null ? defaultKey.id() : null,
                defaultKey != null ? defaultKey.label() : null,
                defaultKey != null ? defaultKey.keyHint() : null,
                effectiveSecretRef,
                providerKeys);
    }

    private String normalizeRequiredProvider(String rawProviderId) {
        if (rawProviderId == null || rawProviderId.isBlank()) {
            throw new IllegalArgumentException("providerId is required.");
        }
        return rawProviderId.trim().toLowerCase(Locale.ROOT);
    }

    private ProviderDescriptor requireProvider(String providerId) {
        return catalog.findProvider(providerId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Unsupported model provider: '" + providerId + "'."));
    }

    private static String validateLabel(String rawLabel) {
        if (rawLabel == null || rawLabel.trim().isEmpty()) {
            throw new IllegalArgumentException("API key name is required.");
        }
        String trimmed = rawLabel.trim();
        if (trimmed.length() > 64) {
            throw new IllegalArgumentException("API key name must be at most 64 characters.");
        }
        return trimmed;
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
