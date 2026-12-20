import {
  AlertCircle,
  Check,
  CheckCircle2,
  Cloud,
  Fingerprint,
  KeyRound,
  Laptop,
  Loader2,
  Lock,
  Pencil,
  PlugZap,
  Plus,
  ShieldCheck,
  Sparkles,
  Star,
  Trash2,
  Unlock,
  X,
} from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useModelConfig } from "@/features/models/ModelConfigProvider";
import { cn } from "@/lib/cn";
import { getPlatformInfo } from "@/lib/platform";

export interface ModelProviderSectionProps {
  platformHint?: string | null;
}

const CUSTOM_MODEL_OPTION = "__custom__";

export function ModelProviderSection({
  platformHint,
}: ModelProviderSectionProps) {
  const {
    catalog,
    config,
    loading,
    sessionStatus,
    unlockingSession,
    lockingSession,
    savingConfig,
    managingKeys,
    testingConnection,
    error,
    authNotice,
    testResult,
    testError,
    clearAuthNotice,
    resolveModelDisplayName,
    getProviderKeys,
    getDefaultKeyForProvider,
    lockSession,
    saveConfig,
    addApiKey,
    renameApiKey,
    setDefaultApiKey,
    deleteApiKey,
    testConnection,
  } = useModelConfig();

  const platform = getPlatformInfo(platformHint);
  const credentialStoreTitle = platform.isLinux
    ? "System Keyring"
    : platform.credentialStoreName;

  const initialProviderId =
    config?.active?.providerId ?? catalog[0]?.providerId ?? "gemini";

  const [selectedProviderId, setSelectedProviderId] =
    useState<string>(initialProviderId);
  const [selectedModelOption, setSelectedModelOption] = useState<string>("");
  const [customModelId, setCustomModelId] = useState<string>("");
  const [baseUrl, setBaseUrl] = useState<string>("");
  const [privacyConsent, setPrivacyConsent] = useState<boolean>(false);
  const [savedNotice, setSavedNotice] = useState<string | null>(null);
  const [modelSavedBadge, setModelSavedBadge] = useState<boolean>(false);

  const initializedProviderRef = useRef<boolean>(false);
  const lastSyncedSignatureRef = useRef<string | null>(null);

  // Add named API key form state (ephemeral; secret is cleared immediately after Keychain save)
  const [showAddKeyForm, setShowAddKeyForm] = useState<boolean>(false);
  const [newKeyLabel, setNewKeyLabel] = useState<string>("");
  const [newKeySecret, setNewKeySecret] = useState<string>("");
  const [newKeyMakeDefault, setNewKeyMakeDefault] = useState<boolean>(true);

  // Inline rename state
  const [editingKeyId, setEditingKeyId] = useState<string | null>(null);
  const [editingKeyLabel, setEditingKeyLabel] = useState<string>("");

  const activeProviderDescriptor =
    catalog.find((p) => p.providerId === selectedProviderId) ??
    catalog[0] ??
    null;

  const savedForSelected =
    config?.configuredProviders.find(
      (c) => c.providerId === activeProviderDescriptor?.providerId,
    ) ?? null;

  const providerKeys = activeProviderDescriptor
    ? getProviderKeys(activeProviderDescriptor.providerId)
    : [];
  const defaultProviderKey = activeProviderDescriptor
    ? getDefaultKeyForProvider(activeProviderDescriptor.providerId)
    : null;

  // Sync draft form whenever user switches provider tabs OR saved backend config arrives/updates.
  // Using a signature ref guarantees backend config updates always sync accurately without
  // overwriting in-progress user edits while typing a custom model ID or base URL.
  const backendSyncSignature = activeProviderDescriptor
    ? [
        activeProviderDescriptor.providerId,
        catalog.length,
        config ? "loaded" : "pending",
        savedForSelected?.modelId ?? "",
        savedForSelected?.baseUrl ?? "",
        savedForSelected?.privacyAcknowledged ? "1" : "0",
      ].join("|")
    : null;

  useEffect(() => {
    if (!activeProviderDescriptor || !backendSyncSignature) return;
    if (lastSyncedSignatureRef.current === backendSyncSignature) return;
    lastSyncedSignatureRef.current = backendSyncSignature;

    const defaultModel = activeProviderDescriptor.models[0]?.modelId ?? "";
    const resolvedModel = savedForSelected?.modelId ?? defaultModel;
    const isCurated = activeProviderDescriptor.models.some(
      (m) => m.modelId === resolvedModel,
    );

    setSelectedModelOption(isCurated ? resolvedModel : CUSTOM_MODEL_OPTION);
    setCustomModelId(isCurated ? "" : resolvedModel);
    setBaseUrl(
      savedForSelected?.baseUrl ??
        activeProviderDescriptor.defaultBaseUrl ??
        "",
    );
    setPrivacyConsent(
      activeProviderDescriptor.locality === "LOCAL" ||
        Boolean(savedForSelected?.privacyAcknowledged),
    );
    setNewKeyLabel("");
    setNewKeySecret("");
    setNewKeyMakeDefault(true);
    setEditingKeyId(null);
    setEditingKeyLabel("");
    clearAuthNotice();
  }, [
    activeProviderDescriptor,
    backendSyncSignature,
    clearAuthNotice,
    savedForSelected?.baseUrl,
    savedForSelected?.modelId,
    savedForSelected?.privacyAcknowledged,
  ]);

  // Auto-open the Add Key form when a cloud provider has no saved keys yet.
  useEffect(() => {
    if (
      activeProviderDescriptor?.requiresApiKey &&
      providerKeys.length === 0 &&
      !savedForSelected?.hasApiKey
    ) {
      setShowAddKeyForm(true);
    }
  }, [
    activeProviderDescriptor?.providerId,
    activeProviderDescriptor?.requiresApiKey,
    providerKeys.length,
    savedForSelected?.hasApiKey,
  ]);

  // Initialize selected provider tab to the active backend provider once config arrives.
  useEffect(() => {
    if (!initializedProviderRef.current && config?.active?.providerId) {
      initializedProviderRef.current = true;
      setSelectedProviderId(config.active.providerId);
    }
  }, [config?.active?.providerId]);

  const effectiveModelId =
    selectedModelOption === CUSTOM_MODEL_OPTION
      ? customModelId.trim()
      : selectedModelOption;

  const selectedModelDescriptor = activeProviderDescriptor?.models.find(
    (m) => m.modelId === effectiveModelId,
  );

  const isCloud = activeProviderDescriptor?.locality === "CLOUD";
  const hasStoredKey =
    providerKeys.length > 0 || Boolean(savedForSelected?.hasApiKey);
  const hasPendingInlineKey = newKeySecret.trim().length > 0;
  const needsKey =
    Boolean(activeProviderDescriptor?.requiresApiKey) &&
    !hasStoredKey &&
    !hasPendingInlineKey;
  const needsConsent = isCloud && !privacyConsent;
  const canSave =
    Boolean(activeProviderDescriptor) &&
    effectiveModelId.length > 0 &&
    !needsKey &&
    !needsConsent &&
    !savingConfig &&
    !managingKeys;

  const canQuickPersistModel =
    Boolean(activeProviderDescriptor) &&
    !needsKey &&
    !needsConsent &&
    !savingConfig &&
    !managingKeys;

  const hasUnsavedModelChange =
    effectiveModelId.length > 0 &&
    savedForSelected !== null &&
    effectiveModelId !== savedForSelected.modelId;

  const persistSelectedModel = (modelIdToSave: string) => {
    if (!activeProviderDescriptor || !modelIdToSave.trim()) return;
    const cleanModelId = modelIdToSave.trim();
    const shouldActivate = Boolean(savedForSelected?.active) || !config?.active;
    setSavedNotice(null);
    setModelSavedBadge(false);
    saveConfig(
      {
        providerId: activeProviderDescriptor.providerId,
        modelId: cleanModelId,
        baseUrl: baseUrl.trim() ? baseUrl.trim() : null,
        apiKey: null,
        keyLabel: null,
        activate: shouldActivate,
        privacyAcknowledged: !isCloud || privacyConsent,
      },
      () => {
        const friendly = resolveModelDisplayName(
          activeProviderDescriptor.providerId,
          cleanModelId,
        );
        setModelSavedBadge(true);
        setSavedNotice(
          `Saved model "${friendly}" (${cleanModelId}) for ${activeProviderDescriptor.displayName}.`,
        );
      },
    );
  };

  const handleModelOptionChange = (nextOption: string) => {
    setSelectedModelOption(nextOption);
    setModelSavedBadge(false);
    if (nextOption === CUSTOM_MODEL_OPTION) {
      return;
    }
    // When this provider already has an API key (or is local) and privacy consent,
    // immediately persist curated model changes to the backend so workflows stay in sync.
    if (
      canQuickPersistModel &&
      nextOption &&
      nextOption !== savedForSelected?.modelId
    ) {
      persistSelectedModel(nextOption);
    }
  };

  const biometryLabel =
    sessionStatus?.biometryType === "touch_id"
      ? "Touch ID"
      : sessionStatus?.biometryType === "face_id"
        ? "Face ID"
        : sessionStatus?.biometryType === "optic_id"
          ? "Optic ID"
          : sessionStatus?.biometryType === "windows_hello"
            ? "Windows Hello"
            : "Device Auth";

  const handleAddKey = () => {
    if (!activeProviderDescriptor) return;
    const cleanLabel = newKeyLabel.trim();
    const cleanKey = newKeySecret.trim();
    if (!cleanLabel || !cleanKey) return;
    setSavedNotice(null);
    setModelSavedBadge(false);
    addApiKey(
      {
        providerId: activeProviderDescriptor.providerId,
        label: cleanLabel,
        apiKey: cleanKey,
        makeDefault: providerKeys.length === 0 || newKeyMakeDefault,
      },
      () => {
        // Security invariant: never retain raw API keys in React state after saving to Keychain.
        setNewKeyLabel("");
        setNewKeySecret("");
        setShowAddKeyForm(false);

        // If consent is already granted (or provider is local) and a model is chosen,
        // also persist the selected model config so workflows immediately reflect it.
        if (effectiveModelId && (!isCloud || privacyConsent)) {
          const shouldActivate =
            Boolean(savedForSelected?.active) || !config?.active;
          saveConfig(
            {
              providerId: activeProviderDescriptor.providerId,
              modelId: effectiveModelId,
              baseUrl: baseUrl.trim() ? baseUrl.trim() : null,
              apiKey: null,
              keyLabel: null,
              activate: shouldActivate,
              privacyAcknowledged: !isCloud || privacyConsent,
            },
            () => {
              const friendly = resolveModelDisplayName(
                activeProviderDescriptor.providerId,
                effectiveModelId,
              );
              setModelSavedBadge(true);
              setSavedNotice(
                `Saved key "${cleanLabel}" to ${platform.credentialStoreName} and saved model ${friendly} (${effectiveModelId}).`,
              );
            },
          );
        } else {
          setSavedNotice(
            `Saved API key "${cleanLabel}" to ${platform.credentialStoreName}. Accept the disclosure below and click Save & Activate to finish setup.`,
          );
        }
      },
    );
  };

  const handleCommitRename = (keyId: string) => {
    const trimmed = editingKeyLabel.trim();
    if (!trimmed) return;
    renameApiKey({ keyId, label: trimmed }, () => {
      setEditingKeyId(null);
      setEditingKeyLabel("");
      setSavedNotice(`Renamed API key to "${trimmed}".`);
    });
  };

  const handleSave = () => {
    if (!activeProviderDescriptor || !canSave) return;
    setSavedNotice(null);
    saveConfig(
      {
        providerId: activeProviderDescriptor.providerId,
        modelId: effectiveModelId,
        baseUrl: baseUrl.trim() ? baseUrl.trim() : null,
        apiKey: newKeySecret.trim() ? newKeySecret.trim() : null,
        keyLabel: newKeyLabel.trim() ? newKeyLabel.trim() : null,
        activate: true,
        privacyAcknowledged: !isCloud || privacyConsent,
      },
      () => {
        // Security invariant: never retain raw API keys in React state after saving to Keychain.
        setNewKeyLabel("");
        setNewKeySecret("");
        setShowAddKeyForm(false);
        setModelSavedBadge(true);
        const friendly = resolveModelDisplayName(
          activeProviderDescriptor.providerId,
          effectiveModelId,
        );
        setSavedNotice(
          `${activeProviderDescriptor.displayName} · ${friendly} (${effectiveModelId}) is now active.`,
        );
      },
    );
  };

  const handleTest = () => {
    if (!activeProviderDescriptor || !effectiveModelId) return;
    void testConnection({
      providerId: activeProviderDescriptor.providerId,
      modelId: effectiveModelId,
      baseUrl: baseUrl.trim() ? baseUrl.trim() : null,
    });
  };

  return (
    <section className="space-y-5 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)]">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <KeyRound className="h-4 w-4 text-[var(--status-violet)]" />
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              AI Model Providers &amp; {credentialStoreTitle}
            </h2>
          </div>
          <p className="mt-1 text-xs leading-relaxed text-[var(--text-secondary)]">
            Store multiple named API keys in {platform.credentialStoreName},
            choose a persistent default key per provider, and unlock lazily with{" "}
            {biometryLabel} only when running an AI workflow.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {sessionStatus && (
            <div className="flex items-center gap-1.5">
              <Badge variant={sessionStatus.unlocked ? "success" : "neutral"}>
                {sessionStatus.unlocked ? (
                  <Unlock className="h-3 w-3" />
                ) : (
                  <Fingerprint className="h-3 w-3" />
                )}
                {sessionStatus.unlocked
                  ? `Session Unlocked (${biometryLabel})`
                  : `${biometryLabel} Ready · Locked`}
              </Badge>
              {sessionStatus.unlocked && (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  disabled={lockingSession}
                  onClick={() => void lockSession()}
                  className="h-6 px-2 text-[11px]"
                >
                  <Lock className="h-3 w-3" />
                  Lock Now
                </Button>
              )}
            </div>
          )}

          {config?.active ? (
            <Badge
              variant={
                config.active.locality === "LOCAL" ? "success" : "violet"
              }
            >
              <Sparkles className="h-3 w-3" />
              Active:{" "}
              {resolveModelDisplayName(
                config.active.providerId,
                config.active.modelId,
              )}{" "}
              · {config.active.displayName}
              {config.active.defaultKeyLabel
                ? ` · ${config.active.defaultKeyLabel}`
                : ""}
            </Badge>
          ) : (
            <Badge variant="warning">No AI Model Active</Badge>
          )}
        </div>
      </div>

      {loading && catalog.length === 0 ? (
        <div className="h-36 animate-pulse rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]" />
      ) : (
        <>
          {/* Provider Selector Grid */}
          <div
            role="radiogroup"
            aria-label="AI model provider"
            className="grid gap-2.5 sm:grid-cols-3"
          >
            {catalog.map((provider) => {
              const selected =
                activeProviderDescriptor?.providerId === provider.providerId;
              const saved = config?.configuredProviders.find(
                (c) => c.providerId === provider.providerId,
              );
              const keysCount = getProviderKeys(provider.providerId).length;
              const isActive = Boolean(saved?.active);
              return (
                <button
                  key={provider.providerId}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  onClick={() => {
                    setSelectedProviderId(provider.providerId);
                    setSavedNotice(null);
                    setModelSavedBadge(false);
                  }}
                  className={cn(
                    "flex flex-col items-start gap-1.5 rounded-xl border p-3.5 text-left transition-all focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
                    selected
                      ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)] shadow-[var(--shadow-card)] ring-1 ring-[var(--accent-border)]"
                      : "border-[var(--border-default)] bg-[var(--bg-canvas)] hover:border-[var(--border-strong)] hover:bg-[var(--bg-elevated)]",
                  )}
                >
                  <div className="flex w-full items-center justify-between gap-2">
                    <span className="flex items-center gap-1.5 text-xs font-semibold text-[var(--text-primary)]">
                      {provider.locality === "LOCAL" ? (
                        <Laptop className="h-3.5 w-3.5 text-[var(--status-success)]" />
                      ) : (
                        <Cloud className="h-3.5 w-3.5 text-[var(--status-violet)]" />
                      )}
                      {provider.displayName}
                    </span>
                    {isActive ? (
                      <Badge variant="success">Active</Badge>
                    ) : (
                      <Badge
                        variant={
                          provider.locality === "LOCAL" ? "neutral" : "violet"
                        }
                      >
                        {provider.locality === "LOCAL" ? "Local" : "Cloud"}
                      </Badge>
                    )}
                  </div>
                  <p className="line-clamp-2 text-[11px] leading-snug text-[var(--text-secondary)]">
                    {provider.description}
                  </p>
                  {provider.requiresApiKey && keysCount > 0 && (
                    <span className="text-[10px] font-medium text-[var(--text-muted)]">
                      {keysCount} saved {keysCount === 1 ? "key" : "keys"}
                    </span>
                  )}
                </button>
              );
            })}
          </div>

          {activeProviderDescriptor && (
            <div className="space-y-4 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-4">
              {/* Model Selection */}
              <div className="space-y-1.5">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <label
                    htmlFor="model-select"
                    className="block text-xs font-medium text-[var(--text-primary)]"
                  >
                    Model
                  </label>
                  <div className="flex items-center gap-1.5">
                    {savingConfig && (
                      <span className="inline-flex items-center gap-1 text-[11px] text-[var(--text-muted)]">
                        <Loader2 className="h-3 w-3 animate-spin" />
                        Saving…
                      </span>
                    )}
                    {!savingConfig &&
                      modelSavedBadge &&
                      !hasUnsavedModelChange && (
                        <Badge variant="success">
                          <Check className="h-2.5 w-2.5" />
                          Saved
                        </Badge>
                      )}
                    {!savingConfig && hasUnsavedModelChange && (
                      <Badge variant="warning">Unsaved change</Badge>
                    )}
                  </div>
                </div>
                <select
                  id="model-select"
                  value={selectedModelOption}
                  onChange={(e) => handleModelOptionChange(e.target.value)}
                  className="h-9 w-full rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-3 text-xs text-[var(--text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]"
                >
                  {activeProviderDescriptor.models.map((m) => (
                    <option key={m.modelId} value={m.modelId}>
                      {m.displayName} ({m.modelId}) —{" "}
                      {m.tier === "RECOMMENDED" ? "Recommended" : m.tier}
                    </option>
                  ))}
                  <option value={CUSTOM_MODEL_OPTION}>Custom model ID…</option>
                </select>

                {selectedModelOption === CUSTOM_MODEL_OPTION && (
                  <div className="mt-2 flex items-center gap-2">
                    <Input
                      aria-label="Custom model ID"
                      placeholder="e.g. gemini-3.5-flash-lite or custom-model-name"
                      value={customModelId}
                      onChange={(e) => {
                        setCustomModelId(e.target.value);
                        setModelSavedBadge(false);
                      }}
                      onKeyDown={(e) => {
                        if (
                          e.key === "Enter" &&
                          canQuickPersistModel &&
                          customModelId.trim()
                        ) {
                          e.preventDefault();
                          persistSelectedModel(customModelId);
                        }
                      }}
                      className="font-mono text-xs"
                    />
                    {canQuickPersistModel && (
                      <Button
                        type="button"
                        size="sm"
                        variant="secondary"
                        disabled={
                          savingConfig ||
                          !customModelId.trim() ||
                          customModelId.trim() === savedForSelected?.modelId
                        }
                        onClick={() => persistSelectedModel(customModelId)}
                        className="shrink-0"
                      >
                        {savingConfig ? (
                          <Loader2 className="h-3.5 w-3.5 animate-spin" />
                        ) : (
                          <Check className="h-3.5 w-3.5" />
                        )}
                        Save Model
                      </Button>
                    )}
                  </div>
                )}

                {selectedModelDescriptor && (
                  <div className="mt-2 flex flex-wrap items-center gap-1.5 text-[11px] text-[var(--text-secondary)]">
                    <Badge
                      variant={
                        selectedModelDescriptor.tier === "RECOMMENDED"
                          ? "success"
                          : "neutral"
                      }
                    >
                      {selectedModelDescriptor.tier === "RECOMMENDED"
                        ? "Recommended"
                        : selectedModelDescriptor.tier}
                    </Badge>
                    <span>{selectedModelDescriptor.costHint}</span>
                    <span>·</span>
                    <span>
                      {(
                        selectedModelDescriptor.contextWindowTokens / 1000
                      ).toLocaleString()}
                      K context
                    </span>
                  </div>
                )}
              </div>

              {/* Named API Keys Manager (Cloud) or Local Base URL (Ollama) */}
              {activeProviderDescriptor.requiresApiKey ? (
                <div className="space-y-3 rounded-xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-3.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--text-primary)]">
                        <KeyRound className="h-3.5 w-3.5 text-[var(--status-violet)]" />
                        Saved {activeProviderDescriptor.displayName} API Keys
                      </div>
                      <p className="mt-0.5 text-[11px] text-[var(--text-secondary)]">
                        Keys stay encrypted in {platform.credentialStoreName}.
                        Default selection persists in local SQLite.
                      </p>
                    </div>
                    <Button
                      type="button"
                      variant="secondary"
                      size="sm"
                      onClick={() => setShowAddKeyForm((prev) => !prev)}
                      className="h-7 px-2.5 text-[11px]"
                    >
                      {showAddKeyForm ? (
                        <>
                          <X className="h-3 w-3" />
                          Close
                        </>
                      ) : (
                        <>
                          <Plus className="h-3 w-3" />
                          Add API Key
                        </>
                      )}
                    </Button>
                  </div>

                  {/* List of Saved Named Keys */}
                  {providerKeys.length > 0 ? (
                    <div
                      role="list"
                      aria-label={`${activeProviderDescriptor.displayName} saved API keys`}
                      className="space-y-2"
                    >
                      {providerKeys.map((keyItem) => {
                        const isEditing = editingKeyId === keyItem.id;
                        return (
                          <div
                            key={keyItem.id}
                            role="listitem"
                            className={cn(
                              "flex flex-wrap items-center justify-between gap-2 rounded-lg border px-3 py-2.5 text-xs transition-colors",
                              keyItem.isDefault
                                ? "border-[var(--accent-border)] bg-[var(--bg-elevated)]"
                                : "border-[var(--border-subtle)] bg-[var(--bg-canvas)]",
                            )}
                          >
                            <div className="min-w-0 flex-1">
                              {isEditing ? (
                                <div className="flex items-center gap-1.5">
                                  <Input
                                    aria-label="Rename API key"
                                    value={editingKeyLabel}
                                    onChange={(e) =>
                                      setEditingKeyLabel(e.target.value)
                                    }
                                    onKeyDown={(e) => {
                                      if (e.key === "Enter") {
                                        handleCommitRename(keyItem.id);
                                      } else if (e.key === "Escape") {
                                        setEditingKeyId(null);
                                      }
                                    }}
                                    className="h-7 max-w-[220px] text-xs"
                                    maxLength={64}
                                  />
                                  <Button
                                    type="button"
                                    size="sm"
                                    variant="primary"
                                    disabled={
                                      managingKeys || !editingKeyLabel.trim()
                                    }
                                    onClick={() =>
                                      handleCommitRename(keyItem.id)
                                    }
                                    className="h-7 px-2 text-[11px]"
                                  >
                                    <Check className="h-3 w-3" />
                                    Save
                                  </Button>
                                  <Button
                                    type="button"
                                    size="sm"
                                    variant="ghost"
                                    onClick={() => setEditingKeyId(null)}
                                    className="h-7 px-1.5 text-[11px]"
                                  >
                                    <X className="h-3 w-3" />
                                  </Button>
                                </div>
                              ) : (
                                <div className="flex flex-wrap items-center gap-2">
                                  <span className="truncate font-semibold text-[var(--text-primary)]">
                                    {keyItem.label}
                                  </span>
                                  <span className="font-mono text-[11px] text-[var(--text-muted)]">
                                    {keyItem.keyHint}
                                  </span>
                                  {keyItem.isDefault && (
                                    <Badge variant="success">
                                      <Star className="h-2.5 w-2.5 fill-current" />
                                      Default
                                    </Badge>
                                  )}
                                </div>
                              )}
                            </div>

                            {!isEditing && (
                              <div className="flex items-center gap-1">
                                {!keyItem.isDefault && (
                                  <Button
                                    type="button"
                                    variant="ghost"
                                    size="sm"
                                    disabled={managingKeys}
                                    onClick={() =>
                                      setDefaultApiKey(keyItem.id, () =>
                                        setSavedNotice(
                                          `"${keyItem.label}" is now the default ${activeProviderDescriptor.displayName} key.`,
                                        ),
                                      )
                                    }
                                    className="h-7 px-2 text-[11px]"
                                  >
                                    <Star className="h-3 w-3" />
                                    Set Default
                                  </Button>
                                )}
                                <Button
                                  type="button"
                                  variant="ghost"
                                  size="sm"
                                  aria-label={`Rename ${keyItem.label}`}
                                  disabled={managingKeys}
                                  onClick={() => {
                                    setEditingKeyId(keyItem.id);
                                    setEditingKeyLabel(keyItem.label);
                                  }}
                                  className="h-7 px-2 text-[11px]"
                                >
                                  <Pencil className="h-3 w-3" />
                                </Button>
                                <Button
                                  type="button"
                                  variant="ghost"
                                  size="sm"
                                  aria-label={`Delete ${keyItem.label}`}
                                  disabled={managingKeys}
                                  onClick={() =>
                                    deleteApiKey(keyItem.id, () =>
                                      setSavedNotice(
                                        `Deleted "${keyItem.label}" and locked the credential session cache.`,
                                      ),
                                    )
                                  }
                                  className="h-7 px-2 text-[11px] text-[var(--status-danger)] hover:text-[var(--status-danger)]"
                                >
                                  <Trash2 className="h-3 w-3" />
                                </Button>
                              </div>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  ) : (
                    <div className="rounded-lg border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-3 py-2.5 text-[11px] text-[var(--text-secondary)]">
                      No API keys saved for{" "}
                      {activeProviderDescriptor.displayName} yet. Add a named
                      key below to get started.
                    </div>
                  )}

                  {/* Add New Named API Key Form */}
                  {showAddKeyForm && (
                    <div className="space-y-2.5 rounded-lg border border-[var(--border-default)] bg-[var(--bg-canvas)] p-3">
                      <div className="grid gap-2.5 sm:grid-cols-2">
                        <div className="space-y-1">
                          <label
                            htmlFor="provider-api-key-name"
                            className="block text-[11px] font-medium text-[var(--text-primary)]"
                          >
                            Key Name
                          </label>
                          <Input
                            id="provider-api-key-name"
                            type="text"
                            placeholder={`e.g. Personal ${activeProviderDescriptor.displayName} Free`}
                            value={newKeyLabel}
                            onChange={(e) => setNewKeyLabel(e.target.value)}
                            maxLength={64}
                            className="text-xs"
                          />
                        </div>

                        <div className="space-y-1">
                          <label
                            htmlFor="provider-api-key"
                            className="block text-[11px] font-medium text-[var(--text-primary)]"
                          >
                            API Key Secret
                          </label>
                          <Input
                            id="provider-api-key"
                            type="password"
                            autoComplete="off"
                            spellCheck={false}
                            placeholder={`Paste your ${activeProviderDescriptor.displayName} API key`}
                            value={newKeySecret}
                            onChange={(e) => setNewKeySecret(e.target.value)}
                            className="font-mono text-xs"
                          />
                        </div>
                      </div>

                      <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5">
                        <label className="flex cursor-pointer items-center gap-2 text-[11px] text-[var(--text-secondary)]">
                          <input
                            type="checkbox"
                            checked={
                              providerKeys.length === 0 || newKeyMakeDefault
                            }
                            disabled={providerKeys.length === 0}
                            onChange={(e) =>
                              setNewKeyMakeDefault(e.target.checked)
                            }
                            className="h-3.5 w-3.5 rounded border-[var(--border-strong)] accent-[var(--accent-primary)]"
                          />
                          <span>
                            Set as default key for{" "}
                            {activeProviderDescriptor.displayName}
                          </span>
                        </label>

                        <Button
                          type="button"
                          variant="secondary"
                          size="sm"
                          disabled={
                            managingKeys ||
                            !newKeyLabel.trim() ||
                            !newKeySecret.trim()
                          }
                          onClick={handleAddKey}
                          className="h-7 px-3 text-[11px]"
                        >
                          {managingKeys ? (
                            <Loader2 className="h-3 w-3 animate-spin" />
                          ) : (
                            <ShieldCheck className="h-3 w-3" />
                          )}
                          Save Key to {credentialStoreTitle}
                        </Button>
                      </div>
                    </div>
                  )}
                </div>
              ) : (
                <div className="space-y-1.5">
                  <label
                    htmlFor="provider-base-url"
                    className="block text-xs font-medium text-[var(--text-primary)]"
                  >
                    Local Ollama Server URL
                  </label>
                  <Input
                    id="provider-base-url"
                    type="url"
                    placeholder="http://127.0.0.1:11434"
                    value={baseUrl}
                    onChange={(e) => setBaseUrl(e.target.value)}
                    className="font-mono text-xs"
                  />
                </div>
              )}

              {/* Outbound Privacy Disclosure & Required Consent (Cloud) vs Local Badge */}
              {isCloud ? (
                <div className="space-y-2.5 rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] p-3.5 text-xs">
                  <div className="flex items-center gap-1.5 font-semibold text-[var(--status-warning)]">
                    <Cloud className="h-3.5 w-3.5" />
                    Outbound Cloud Data Disclosure
                  </div>
                  <p className="leading-relaxed text-[var(--text-secondary)]">
                    {activeProviderDescriptor.privacyDisclosure}
                  </p>
                  <label className="flex cursor-pointer items-start gap-2 pt-0.5 text-[11px] font-medium text-[var(--text-primary)]">
                    <input
                      type="checkbox"
                      checked={privacyConsent}
                      onChange={(e) => setPrivacyConsent(e.target.checked)}
                      className="mt-0.5 h-3.5 w-3.5 rounded border-[var(--border-strong)] accent-[var(--accent-primary)]"
                    />
                    <span>
                      I understand and consent to sending relevant filenames and
                      bounded text excerpts from user-selected folders to{" "}
                      {activeProviderDescriptor.displayName} when AI workflows
                      run.
                    </span>
                  </label>
                </div>
              ) : (
                <div className="flex items-start gap-2 rounded-xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] p-3.5 text-xs">
                  <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-success)]" />
                  <div>
                    <div className="font-semibold text-[var(--status-success)]">
                      100% Local Inference
                    </div>
                    <p className="mt-0.5 text-[var(--text-secondary)]">
                      {activeProviderDescriptor.privacyDisclosure}
                    </p>
                  </div>
                </div>
              )}

              {/* Feedback Alerts */}
              {authNotice && (
                <div
                  role="alert"
                  className="flex items-start gap-2 rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]"
                >
                  <Fingerprint className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-warning)]" />
                  <span>{authNotice}</span>
                </div>
              )}

              {error && (
                <div
                  role="alert"
                  className="flex items-start gap-2 rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]"
                >
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-danger)]" />
                  <span>{error}</span>
                </div>
              )}

              {savedNotice && (
                <div className="flex items-center gap-2 rounded-xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]">
                  <CheckCircle2 className="h-4 w-4 shrink-0 text-[var(--status-success)]" />
                  <span>{savedNotice}</span>
                </div>
              )}

              {testError && (
                <div
                  role="alert"
                  className="flex items-start gap-2 rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]"
                >
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-danger)]" />
                  <span>{testError}</span>
                </div>
              )}

              {testResult &&
                testResult.providerId ===
                  activeProviderDescriptor.providerId && (
                  <div
                    role="status"
                    className={cn(
                      "space-y-1 rounded-xl border px-3.5 py-2.5 text-xs",
                      testResult.reachable
                        ? "border-[var(--status-success-border)] bg-[var(--status-success-soft)]"
                        : "border-[var(--status-danger-border)] bg-[var(--status-danger-soft)]",
                    )}
                  >
                    <div className="flex items-center justify-between gap-2 font-semibold">
                      <span
                        className={
                          testResult.reachable
                            ? "text-[var(--status-success)]"
                            : "text-[var(--status-danger)]"
                        }
                      >
                        {testResult.reachable
                          ? "Connection Verified"
                          : (testResult.errorCode ?? "Connection Failed")}
                      </span>
                      <span className="font-mono text-[11px] tabular-nums text-[var(--text-muted)]">
                        {testResult.latencyMs} ms
                      </span>
                    </div>
                    <div className="text-[var(--text-primary)]">
                      {testResult.message}
                    </div>
                    {testResult.recoveryHint && (
                      <div className="text-[var(--text-secondary)]">
                        Hint: {testResult.recoveryHint}
                      </div>
                    )}
                  </div>
                )}

              {/* Actions */}
              <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                <Button
                  type="button"
                  variant="secondary"
                  size="sm"
                  disabled={
                    testingConnection ||
                    unlockingSession ||
                    !effectiveModelId ||
                    (activeProviderDescriptor.requiresApiKey && !hasStoredKey)
                  }
                  onClick={handleTest}
                >
                  {testingConnection || unlockingSession ? (
                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                  ) : (
                    <PlugZap className="h-3.5 w-3.5" />
                  )}
                  {unlockingSession
                    ? `Waiting for ${biometryLabel}…`
                    : testingConnection
                      ? "Testing…"
                      : defaultProviderKey
                        ? `Test with "${defaultProviderKey.label}"`
                        : "Test Connection"}
                </Button>

                <Button
                  type="button"
                  variant="primary"
                  size="sm"
                  disabled={!canSave}
                  onClick={handleSave}
                >
                  {savingConfig ? (
                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                  ) : (
                    <CheckCircle2 className="h-3.5 w-3.5" />
                  )}
                  {savingConfig ? "Saving…" : "Save & Activate"}
                </Button>
              </div>
            </div>
          )}
        </>
      )}
    </section>
  );
}
