import {
  AlertCircle,
  ArrowLeft,
  Check,
  Cloud,
  Cpu,
  Fingerprint,
  KeyRound,
  Laptop,
  Loader2,
  RotateCcw,
  Settings,
  ShieldCheck,
  Sparkles,
  Unlock,
} from "lucide-react";
import { useCallback, useState } from "react";
import type {
  StartExecutionPayload,
  SuggestedFolder,
  WorkflowPackage,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { useModelConfig } from "@/features/models/ModelConfigProvider";
import { cn } from "@/lib/cn";
import {
  formatCategory,
  formatExecutionMode,
  formatReversibility,
  isAiExecutionMode,
} from "@/lib/format";
import { DynamicWorkflowForm } from "./DynamicWorkflowForm";

export interface WorkflowConfigViewProps {
  workflow: WorkflowPackage | null;
  prefillInputs?: Record<string, unknown> | null;
  loading: boolean;
  error: string | null;
  suggestedFolders: SuggestedFolder[];
  platformHint?: string | null;
  accessibilityGranted?: boolean;
  resolvedTheme?: "dark" | "light";
  submitting: boolean;
  submitError: string | null;
  onBack: () => void;
  onOpenSettings: () => void;
  onSubmit: (payload: StartExecutionPayload) => void;
}

export function WorkflowConfigView({
  workflow,
  prefillInputs = null,
  loading,
  error,
  suggestedFolders,
  platformHint,
  accessibilityGranted,
  resolvedTheme = "dark",
  submitting,
  submitError,
  onBack,
  onOpenSettings,
  onSubmit,
}: WorkflowConfigViewProps) {
  const {
    activeModel,
    sessionStatus,
    unlockingSession,
    savingConfig,
    authNotice,
    getProviderDescriptor,
    resolveModelDisplayName,
    ensureCredentialsUnlocked,
    saveConfig,
  } = useModelConfig();

  const [modelSwitched, setModelSwitched] = useState(false);
  const [aiInsightsEnabled, setAiInsightsEnabled] = useState<boolean>(
    Boolean(prefillInputs?.includeAiInsights),
  );

  const handleFormValuesChange = useCallback(
    (formValues: Record<string, unknown>) => {
      if ("includeAiInsights" in formValues) {
        setAiInsightsEnabled(Boolean(formValues.includeAiInsights));
      }
    },
    [],
  );

  const hasOptionalAiToggle =
    workflow?.inputSchema.fields.some(
      (field) => field.name === "includeAiInsights",
    ) ?? false;

  const requiresAiModel =
    workflow !== null &&
    isAiExecutionMode(workflow.executionMode) &&
    (!hasOptionalAiToggle || aiInsightsEnabled);
  const showOfflineOptionalBanner =
    workflow !== null && hasOptionalAiToggle && !aiInsightsEnabled;
  const aiModelReady =
    activeModel !== null &&
    (!activeModel.requiresApiKey || activeModel.hasApiKey) &&
    (activeModel.locality === "LOCAL" || activeModel.privacyAcknowledged);

  const activeProviderDescriptor = activeModel
    ? getProviderDescriptor(activeModel.providerId)
    : null;
  const activeModelFriendlyName = activeModel
    ? resolveModelDisplayName(activeModel.providerId, activeModel.modelId)
    : "";
  const availableModels = activeProviderDescriptor?.models ?? [];
  const activeModelInCatalog = availableModels.some(
    (m) => m.modelId === activeModel?.modelId,
  );

  const handleQuickModelChange = (nextModelId: string) => {
    if (!activeModel || !nextModelId || nextModelId === activeModel.modelId) {
      return;
    }
    setModelSwitched(false);
    saveConfig(
      {
        providerId: activeModel.providerId,
        modelId: nextModelId,
        baseUrl: activeModel.baseUrl ?? null,
        apiKey: null,
        keyLabel: null,
        activate: true,
        privacyAcknowledged:
          activeModel.locality === "LOCAL" || activeModel.privacyAcknowledged,
      },
      () => {
        setModelSwitched(true);
      },
    );
  };

  const biometryLabel =
    sessionStatus?.biometryType === "touch_id"
      ? "Touch ID"
      : sessionStatus?.biometryType === "face_id"
        ? "Face ID"
        : sessionStatus?.biometryType === "windows_hello"
          ? "Windows Hello"
          : "Device Auth";

  const handleLaunchWorkflow = async (payload: StartExecutionPayload) => {
    const aiWillRun =
      workflow !== null &&
      isAiExecutionMode(workflow.executionMode) &&
      (!hasOptionalAiToggle || Boolean(payload.inputs.includeAiInsights));

    if (aiWillRun && activeModel?.requiresApiKey) {
      const keyName =
        activeModel.defaultKeyLabel ?? `${activeModel.displayName} API key`;
      const unlocked = await ensureCredentialsUnlocked({
        reason: `Unlock "${keyName}" to run ${workflow?.name ?? "AI workflow"}`,
        providerId: activeModel.providerId,
        secretRef: activeModel.activeSecretRef ?? null,
        requiresApiKey: true,
      });
      if (!unlocked) {
        return;
      }
    }
    onSubmit(payload);
  };

  const isWizard = workflow?.inputSchema.uiLayout === "WIZARD";

  return (
    <div
      className={cn(
        "mx-auto space-y-5 p-6 sm:p-8",
        isWizard ? "max-w-3xl" : "max-w-2xl",
      )}
    >
      <Button variant="ghost" size="sm" onClick={onBack} className="-ml-2">
        <ArrowLeft className="h-3.5 w-3.5" />
        Back to Workflows
      </Button>

      {loading && !workflow && (
        <div className="space-y-4">
          <div className="h-28 animate-pulse rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)]" />
          <div className="h-64 animate-pulse rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)]" />
        </div>
      )}

      {error && (
        <div
          role="alert"
          className="flex items-center gap-2 rounded-xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--status-danger-soft)] px-4 py-3 text-xs text-[var(--text-primary)]"
        >
          <AlertCircle className="h-4 w-4 shrink-0 text-[var(--status-danger)]" />
          <span>{error}</span>
        </div>
      )}

      {!loading && !error && !workflow && (
        <div className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-6 py-14 text-center">
          <AlertCircle className="mb-3 h-7 w-7 text-[var(--text-muted)]" />
          <h2 className="text-sm font-semibold text-[var(--text-primary)]">
            Workflow unavailable
          </h2>
          <p className="mt-1 max-w-sm text-xs text-[var(--text-secondary)]">
            This workflow could not be loaded or is no longer selected. Return
            to the catalogue to pick a workflow.
          </p>
          <Button
            variant="secondary"
            size="sm"
            className="mt-4"
            onClick={onBack}
          >
            <ArrowLeft className="h-3.5 w-3.5" />
            Back to Workflows
          </Button>
        </div>
      )}

      {workflow && (
        <>
          <header className="space-y-3 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-inset)]">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <h1 className="text-lg font-semibold tracking-[-0.01em] text-[var(--text-primary)]">
                  {workflow.name}
                </h1>
                <span className="font-mono text-xs text-[var(--text-muted)]">
                  v{workflow.version}
                </span>
              </div>
              <div className="flex flex-wrap items-center gap-1.5">
                <Badge
                  variant={
                    isAiExecutionMode(workflow.executionMode)
                      ? "violet"
                      : "success"
                  }
                >
                  {isAiExecutionMode(workflow.executionMode) ? (
                    <Sparkles className="h-3 w-3" />
                  ) : (
                    <Cpu className="h-3 w-3" />
                  )}
                  {formatExecutionMode(workflow.executionMode)}
                </Badge>
                <Badge variant="neutral">
                  {formatCategory(workflow.category)}
                </Badge>
                {workflow.reversibility === "REVERSIBLE" && (
                  <Badge variant="success">
                    <RotateCcw className="h-3 w-3" />
                    {formatReversibility(workflow.reversibility)}
                  </Badge>
                )}
              </div>
            </div>

            <p className="text-[13px] leading-relaxed text-[var(--text-secondary)]">
              {workflow.description}
            </p>
          </header>

          {showOfflineOptionalBanner && (
            <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] p-4 text-xs">
              <div className="flex items-start gap-2.5">
                <Cpu className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-success)]" />
                <div>
                  <div className="font-semibold text-[var(--status-success)]">
                    100% Offline Deterministic Audit (Zero LLM Calls)
                  </div>
                  <p className="mt-0.5 text-[var(--text-secondary)]">
                    Runs locally with no API key or network needed. Enable{" "}
                    <strong className="text-[var(--text-primary)]">
                      Include AI Executive Insights
                    </strong>{" "}
                    below to add optional AI themes &amp; cleanup strategy.
                  </p>
                </div>
              </div>
              {aiModelReady && activeModel && (
                <Badge variant="violet">
                  <Sparkles className="h-3 w-3" />
                  AI Ready · {activeModelFriendlyName}
                </Badge>
              )}
            </div>
          )}

          {requiresAiModel && (
            <div
              className={
                !aiModelReady
                  ? "flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] p-4 text-xs"
                  : activeModel.locality === "LOCAL"
                    ? "flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] p-4 text-xs"
                    : "flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[var(--status-violet-border)] bg-[var(--status-violet-soft)] p-4 text-xs"
              }
            >
              {!aiModelReady ? (
                <>
                  <div className="flex items-start gap-2.5">
                    <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-warning)]" />
                    <div>
                      <div className="font-semibold text-[var(--status-warning)]">
                        AI Model Provider Required
                      </div>
                      <p className="mt-0.5 text-[var(--text-secondary)]">
                        Configure Google Gemini, OpenAI, or local Ollama in
                        Settings (with Keychain key &amp; cloud disclosure
                        consent) before running this workflow.
                      </p>
                    </div>
                  </div>
                  <Button
                    type="button"
                    size="sm"
                    variant="primary"
                    onClick={onOpenSettings}
                  >
                    <Settings className="h-3.5 w-3.5" />
                    Configure AI Provider
                  </Button>
                </>
              ) : activeModel.locality === "LOCAL" ? (
                <>
                  <div className="flex items-start gap-2.5">
                    <Laptop className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-success)]" />
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-1.5 font-semibold text-[var(--status-success)]">
                        <span>
                          100% Local Model · {activeModelFriendlyName}
                        </span>
                        <span className="font-normal text-[var(--text-secondary)]">
                          ({activeModel.displayName})
                        </span>
                      </div>
                      <p className="text-[var(--text-secondary)]">
                        No document text or filenames leave this device.
                      </p>
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    {availableModels.length > 0 && (
                      <div className="flex items-center gap-1.5">
                        <select
                          aria-label="Active AI model"
                          value={activeModel.modelId}
                          disabled={savingConfig}
                          onChange={(e) =>
                            handleQuickModelChange(e.target.value)
                          }
                          className="h-8 rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 text-xs text-[var(--text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]"
                        >
                          {!activeModelInCatalog && (
                            <option value={activeModel.modelId}>
                              {activeModel.modelId} (Custom)
                            </option>
                          )}
                          {availableModels.map((m) => (
                            <option key={m.modelId} value={m.modelId}>
                              {m.displayName} ({m.modelId})
                            </option>
                          ))}
                        </select>
                        {savingConfig && (
                          <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--text-muted)]" />
                        )}
                        {!savingConfig && modelSwitched && (
                          <Check
                            aria-label="Model saved"
                            className="h-3.5 w-3.5 text-[var(--status-success)]"
                          />
                        )}
                      </div>
                    )}
                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      onClick={onOpenSettings}
                    >
                      Provider Settings
                    </Button>
                  </div>
                </>
              ) : (
                <>
                  <div className="flex items-start gap-2.5">
                    <Cloud className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-violet)]" />
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-1.5 font-semibold text-[var(--text-primary)]">
                        <span>
                          Active Cloud Model: {activeModelFriendlyName}
                        </span>
                        <span className="font-normal text-[var(--text-secondary)]">
                          · {activeModel.displayName}
                        </span>
                        <Badge variant="success">
                          <ShieldCheck className="h-3 w-3" />
                          Disclosure Consented
                        </Badge>
                      </div>
                      <div className="flex flex-wrap items-center gap-2 text-[11px] text-[var(--text-secondary)]">
                        {activeModel.defaultKeyLabel && (
                          <span className="inline-flex items-center gap-1 font-medium text-[var(--text-primary)]">
                            <KeyRound className="h-3 w-3 text-[var(--status-violet)]" />
                            Key: {activeModel.defaultKeyLabel}
                            {activeModel.defaultKeyHint
                              ? ` (${activeModel.defaultKeyHint})`
                              : ""}
                          </span>
                        )}
                        {sessionStatus && (
                          <Badge
                            variant={
                              sessionStatus.unlocked ? "success" : "neutral"
                            }
                          >
                            {sessionStatus.unlocked ? (
                              <Unlock className="h-3 w-3" />
                            ) : (
                              <Fingerprint className="h-3 w-3" />
                            )}
                            {sessionStatus.unlocked
                              ? "Session unlocked"
                              : `${biometryLabel} unlocks on run`}
                          </Badge>
                        )}
                      </div>
                      <p className="text-[var(--text-secondary)]">
                        Relevant filenames and bounded text excerpts from the
                        folder you choose will be sent to{" "}
                        {activeModel.displayName}.
                      </p>
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    {availableModels.length > 0 && (
                      <div className="flex items-center gap-1.5">
                        <select
                          aria-label="Active AI model"
                          value={activeModel.modelId}
                          disabled={savingConfig}
                          onChange={(e) =>
                            handleQuickModelChange(e.target.value)
                          }
                          className="h-8 rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 text-xs text-[var(--text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]"
                        >
                          {!activeModelInCatalog && (
                            <option value={activeModel.modelId}>
                              {activeModel.modelId} (Custom)
                            </option>
                          )}
                          {availableModels.map((m) => (
                            <option key={m.modelId} value={m.modelId}>
                              {m.displayName} ({m.modelId})
                            </option>
                          ))}
                        </select>
                        {savingConfig && (
                          <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--text-muted)]" />
                        )}
                        {!savingConfig && modelSwitched && (
                          <Check
                            aria-label="Model saved"
                            className="h-3.5 w-3.5 text-[var(--status-success)]"
                          />
                        )}
                      </div>
                    )}
                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      onClick={onOpenSettings}
                    >
                      Manage Keys
                    </Button>
                  </div>
                </>
              )}
            </div>
          )}

          {authNotice && (
            <div
              role="alert"
              className="flex items-center gap-2 rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] px-4 py-3 text-xs text-[var(--text-primary)]"
            >
              <Fingerprint className="h-4 w-4 shrink-0 text-[var(--status-warning)]" />
              <span>{authNotice}</span>
            </div>
          )}

          {submitError && (
            <div
              role="alert"
              className="flex items-center gap-2 rounded-xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--status-danger-soft)] px-4 py-3 text-xs text-[var(--text-primary)]"
            >
              <AlertCircle className="h-4 w-4 shrink-0 text-[var(--status-danger)]" />
              <span>{submitError}</span>
            </div>
          )}

          <DynamicWorkflowForm
            workflow={workflow}
            suggestedFolders={suggestedFolders}
            prefillInputs={prefillInputs}
            platformHint={platformHint}
            accessibilityGranted={accessibilityGranted}
            resolvedTheme={resolvedTheme}
            submitting={submitting || unlockingSession}
            onValuesChange={handleFormValuesChange}
            onCancel={onBack}
            onSubmit={(payload) => void handleLaunchWorkflow(payload)}
          />
        </>
      )}
    </div>
  );
}
