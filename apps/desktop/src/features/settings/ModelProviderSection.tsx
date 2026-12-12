import {
  AlertCircle,
  CheckCircle2,
  Cloud,
  KeyRound,
  Laptop,
  Loader2,
  PlugZap,
  ShieldCheck,
  Sparkles,
  Trash2,
} from "lucide-react";
import { useEffect, useState } from "react";
import type {
  ModelConfigResponse,
  ModelConnectionTestResult,
  ProviderDescriptor,
  SaveModelConfigPayload,
  TestModelConnectionPayload,
} from "@/api/modelClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/cn";
import { getPlatformInfo } from "@/lib/platform";

export interface ModelProviderSectionProps {
  catalog: ProviderDescriptor[];
  config: ModelConfigResponse | null;
  loading: boolean;
  saving: boolean;
  deletingKey: boolean;
  testing: boolean;
  saveError: string | null;
  testResult: ModelConnectionTestResult | null;
  testError: string | null;
  platformHint?: string | null;
  onSave: (payload: SaveModelConfigPayload, onSuccess?: () => void) => void;
  onDeleteKey: (providerId: string) => void;
  onTestConnection: (payload: TestModelConnectionPayload) => void;
}

const CUSTOM_MODEL_OPTION = "__custom__";

export function ModelProviderSection({
  catalog,
  config,
  loading,
  saving,
  deletingKey,
  testing,
  saveError,
  testResult,
  testError,
  platformHint,
  onSave,
  onDeleteKey,
  onTestConnection,
}: ModelProviderSectionProps) {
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
  const [apiKeyDraft, setApiKeyDraft] = useState<string>("");
  const [privacyConsent, setPrivacyConsent] = useState<boolean>(false);
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  const activeProviderDescriptor =
    catalog.find((p) => p.providerId === selectedProviderId) ??
    catalog[0] ??
    null;

  const savedForSelected =
    config?.configuredProviders.find(
      (c) => c.providerId === activeProviderDescriptor?.providerId,
    ) ?? null;

  // Sync draft form whenever user switches provider tabs or initial catalog/config loads.
  useEffect(() => {
    if (!activeProviderDescriptor) return;
    const saved = config?.configuredProviders.find(
      (c) => c.providerId === activeProviderDescriptor.providerId,
    );
    const defaultModel = activeProviderDescriptor.models[0]?.modelId ?? "";
    const resolvedModel = saved?.modelId ?? defaultModel;
    const isCurated = activeProviderDescriptor.models.some(
      (m) => m.modelId === resolvedModel,
    );

    setSelectedModelOption(isCurated ? resolvedModel : CUSTOM_MODEL_OPTION);
    setCustomModelId(isCurated ? "" : resolvedModel);
    setBaseUrl(saved?.baseUrl ?? activeProviderDescriptor.defaultBaseUrl ?? "");
    setPrivacyConsent(
      activeProviderDescriptor.locality === "LOCAL" ||
        Boolean(saved?.privacyAcknowledged),
    );
    setApiKeyDraft("");
    setSavedNotice(null);
  }, [activeProviderDescriptor?.providerId, catalog.length]); // eslint-disable-line react-hooks/exhaustive-deps

  // Keep provider selection synced to active provider when config first arrives.
  useEffect(() => {
    if (config?.active?.providerId && !savedForSelected) {
      setSelectedProviderId(config.active.providerId);
    }
  }, [config?.active?.providerId]); // eslint-disable-line react-hooks/exhaustive-deps

  const effectiveModelId =
    selectedModelOption === CUSTOM_MODEL_OPTION
      ? customModelId.trim()
      : selectedModelOption;

  const selectedModelDescriptor = activeProviderDescriptor?.models.find(
    (m) => m.modelId === effectiveModelId,
  );

  const isCloud = activeProviderDescriptor?.locality === "CLOUD";
  const hasStoredKey = Boolean(savedForSelected?.hasApiKey);
  const needsKey =
    Boolean(activeProviderDescriptor?.requiresApiKey) &&
    !hasStoredKey &&
    apiKeyDraft.trim().length === 0;
  const needsConsent = isCloud && !privacyConsent;
  const canSave =
    Boolean(activeProviderDescriptor) &&
    effectiveModelId.length > 0 &&
    !needsKey &&
    !needsConsent &&
    !saving;

  const handleSave = () => {
    if (!activeProviderDescriptor || !canSave) return;
    setSavedNotice(null);
    onSave(
      {
        providerId: activeProviderDescriptor.providerId,
        modelId: effectiveModelId,
        baseUrl: baseUrl.trim() ? baseUrl.trim() : null,
        apiKey: apiKeyDraft.trim() ? apiKeyDraft.trim() : null,
        activate: true,
        privacyAcknowledged: !isCloud || privacyConsent,
      },
      () => {
        // Security invariant: never retain raw API keys in React state after saving to Keychain.
        setApiKeyDraft("");
        setSavedNotice(
          `${activeProviderDescriptor.displayName} (${effectiveModelId}) is now active.`,
        );
      },
    );
  };

  const handleTest = () => {
    if (!activeProviderDescriptor || !effectiveModelId) return;
    onTestConnection({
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
            Configure the active model used by AI-powered and Hybrid workflows.
            BYO API keys are stored directly in {platform.credentialStoreName}{" "}
            and never saved to SQLite or plaintext files.
          </p>
        </div>

        {config?.active ? (
          <Badge
            variant={config.active.locality === "LOCAL" ? "success" : "violet"}
          >
            <Sparkles className="h-3 w-3" />
            Active: {config.active.displayName} · {config.active.modelId}
          </Badge>
        ) : (
          <Badge variant="warning">No AI Model Active</Badge>
        )}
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
              const isActive = Boolean(saved?.active);
              return (
                <button
                  key={provider.providerId}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  onClick={() => setSelectedProviderId(provider.providerId)}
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
                </button>
              );
            })}
          </div>

          {activeProviderDescriptor && (
            <div className="space-y-4 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-4">
              {/* Model Selection */}
              <div className="space-y-1.5">
                <label
                  htmlFor="model-select"
                  className="block text-xs font-medium text-[var(--text-primary)]"
                >
                  Model
                </label>
                <select
                  id="model-select"
                  value={selectedModelOption}
                  onChange={(e) => setSelectedModelOption(e.target.value)}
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
                  <Input
                    aria-label="Custom model ID"
                    placeholder="e.g. gemini-2.5-flash or custom-model-name"
                    value={customModelId}
                    onChange={(e) => setCustomModelId(e.target.value)}
                    className="mt-2 font-mono text-xs"
                  />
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

              {/* API Key (Keychain-backed) or Local Base URL */}
              {activeProviderDescriptor.requiresApiKey ? (
                <div className="space-y-1.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <label
                      htmlFor="provider-api-key"
                      className="text-xs font-medium text-[var(--text-primary)]"
                    >
                      {activeProviderDescriptor.displayName} API Key
                    </label>
                    {hasStoredKey && (
                      <div className="flex items-center gap-2">
                        <Badge variant="success">
                          <ShieldCheck className="h-3 w-3" />
                          Stored in {platform.credentialStoreName}
                        </Badge>
                        <Button
                          type="button"
                          variant="ghost"
                          size="sm"
                          disabled={deletingKey}
                          onClick={() =>
                            onDeleteKey(activeProviderDescriptor.providerId)
                          }
                          className="h-6 px-2 text-[11px] text-[var(--status-danger)] hover:text-[var(--status-danger)]"
                        >
                          <Trash2 className="h-3 w-3" />
                          Remove Key
                        </Button>
                      </div>
                    )}
                  </div>
                  <Input
                    id="provider-api-key"
                    type="password"
                    autoComplete="off"
                    spellCheck={false}
                    placeholder={
                      hasStoredKey
                        ? "Enter a new key to replace the stored keychain secret"
                        : `Paste your ${activeProviderDescriptor.displayName} API key`
                    }
                    value={apiKeyDraft}
                    onChange={(e) => setApiKeyDraft(e.target.value)}
                    className="font-mono text-xs"
                  />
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
              {saveError && (
                <div
                  role="alert"
                  className="flex items-start gap-2 rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]"
                >
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-danger)]" />
                  <span>{saveError}</span>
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
                    testing ||
                    !effectiveModelId ||
                    (activeProviderDescriptor.requiresApiKey && !hasStoredKey)
                  }
                  onClick={handleTest}
                >
                  {testing ? (
                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                  ) : (
                    <PlugZap className="h-3.5 w-3.5" />
                  )}
                  {testing ? "Testing…" : "Test Connection"}
                </Button>

                <Button
                  type="button"
                  variant="primary"
                  size="sm"
                  disabled={!canSave}
                  onClick={handleSave}
                >
                  {saving ? (
                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                  ) : (
                    <CheckCircle2 className="h-3.5 w-3.5" />
                  )}
                  {saving ? "Saving…" : "Save & Activate"}
                </Button>
              </div>
            </div>
          )}
        </>
      )}
    </section>
  );
}
