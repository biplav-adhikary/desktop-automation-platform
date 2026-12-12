import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type {
  ConfiguredProviderSummary,
  ProviderDescriptor,
} from "@/api/modelClient";
import type { WorkflowPackage } from "@/api/workflowClient";
import {
  ModelConfigContext,
  type ModelConfigContextValue,
} from "@/features/models/ModelConfigProvider";
import { WorkflowConfigView } from "./WorkflowConfigView";

const CATALOG: ProviderDescriptor[] = [
  {
    providerId: "gemini",
    displayName: "Google Gemini",
    description: "Fast models with a free tier.",
    locality: "CLOUD",
    requiresApiKey: true,
    defaultBaseUrl: null,
    privacyDisclosure: "Relevant filenames are sent to Google Gemini.",
    models: [
      {
        providerId: "gemini",
        modelId: "gemini-3.5-flash-lite",
        displayName: "Gemini 3.5 Flash-Lite",
        capabilities: ["TEXT", "STRUCTURED_OUTPUT"],
        contextWindowTokens: 1_000_000,
        locality: "CLOUD",
        tier: "RECOMMENDED",
        costHint: "Fastest free tier",
        privacyNote: "Cloud API",
      },
      {
        providerId: "gemini",
        modelId: "gemini-2.5-flash",
        displayName: "Gemini 2.5 Flash",
        capabilities: ["TEXT", "STRUCTURED_OUTPUT"],
        contextWindowTokens: 1_000_000,
        locality: "CLOUD",
        tier: "RECOMMENDED",
        costHint: "Balanced",
        privacyNote: "Cloud API",
      },
    ],
  },
];

const AI_WORKFLOW: WorkflowPackage = {
  id: "ai-folder-organizer",
  version: "1.0.0",
  schemaVersion: "1.0",
  name: "AI Folder Organizer",
  description: "Organize files with AI and Privacy Shield.",
  category: "cleanup",
  executionMode: "AI_POWERED",
  connectivity: "EITHER",
  reversibility: "REVERSIBLE",
  inputSchema: { fields: [] },
  requiredCapabilities: ["native.fs.scan@1"],
  interactionConstraints: {
    allowedStrategies: ["HEADLESS"],
    allowVisualControl: false,
    allowedAppBundleIds: [],
    pathScopeInputFields: [],
  },
};

const ACTIVE_GEMINI: ConfiguredProviderSummary = {
  providerId: "gemini",
  displayName: "Google Gemini",
  modelId: "gemini-2.5-flash",
  locality: "CLOUD",
  baseUrl: null,
  requiresApiKey: true,
  hasApiKey: true,
  active: true,
  privacyAcknowledged: true,
  privacyAcknowledgedAt: "2026-12-12T10:00:00Z",
  updatedAt: "2026-12-12T10:00:00Z",
  defaultKeyId: "key_1",
  defaultKeyLabel: "Personal Free",
  defaultKeyHint: "AIza••••1111",
  activeSecretRef: "llm.key.default.key_1",
  apiKeys: [],
};

function createMockContext(
  overrides: Partial<ModelConfigContextValue> = {},
): ModelConfigContextValue {
  return {
    catalog: CATALOG,
    config: {
      active: ACTIVE_GEMINI,
      configuredProviders: [ACTIVE_GEMINI],
      apiKeys: [],
    },
    activeModel: ACTIVE_GEMINI,
    allApiKeys: [],
    loading: false,
    sessionStatus: {
      unlocked: false,
      biometryType: "touch_id",
      biometryAvailable: true,
      deviceAuthAvailable: true,
      cachedKeyCount: 0,
      storageMode: "macos_data_protection_keychain",
    },
    unlockingSession: false,
    lockingSession: false,
    savingConfig: false,
    managingKeys: false,
    testingConnection: false,
    error: null,
    authNotice: null,
    testResult: null,
    testError: null,
    clearAuthNotice: vi.fn(),
    getProviderDescriptor: (providerId) =>
      CATALOG.find((p) => p.providerId === providerId) ?? null,
    resolveModelDisplayName: (providerId, modelId) =>
      CATALOG.find((p) => p.providerId === providerId)?.models.find(
        (m) => m.modelId === modelId,
      )?.displayName ?? modelId,
    getProviderKeys: () => [],
    getDefaultKeyForProvider: () => null,
    ensureCredentialsUnlocked: vi.fn().mockResolvedValue(true),
    lockSession: vi.fn().mockResolvedValue(undefined),
    saveConfig: vi.fn(),
    addApiKey: vi.fn(),
    renameApiKey: vi.fn(),
    setDefaultApiKey: vi.fn(),
    deleteApiKey: vi.fn(),
    testConnection: vi.fn().mockResolvedValue(undefined),
    ...overrides,
  };
}

describe("WorkflowConfigView", () => {
  it("shows unified AI-Powered label, category badge, accurate model name, and persists inline model switch", () => {
    const saveConfig = vi.fn((_payload, onSuccess?: () => void) => {
      onSuccess?.();
    });

    render(
      <ModelConfigContext.Provider value={createMockContext({ saveConfig })}>
        <WorkflowConfigView
          workflow={AI_WORKFLOW}
          loading={false}
          error={null}
          suggestedFolders={[]}
          submitting={false}
          submitError={null}
          onBack={vi.fn()}
          onOpenSettings={vi.fn()}
          onSubmit={vi.fn()}
        />
      </ModelConfigContext.Provider>,
    );

    // Unified AI-Powered label (no Hybrid) and Cleanup category badge
    expect(screen.getByText("AI-Powered")).toBeInTheDocument();
    expect(screen.queryByText(/^Hybrid$/i)).toBeNull();
    expect(screen.getByText("Cleanup")).toBeInTheDocument();

    // Resolved active model display name
    expect(
      screen.getByText(/Active Cloud Model: Gemini 2.5 Flash/i),
    ).toBeInTheDocument();

    // Inline model switcher saves new model straight to backend
    const select = screen.getByLabelText(
      /Active AI model/i,
    ) as HTMLSelectElement;
    expect(select.value).toBe("gemini-2.5-flash");

    fireEvent.change(select, {
      target: { value: "gemini-3.5-flash-lite" },
    });

    expect(saveConfig).toHaveBeenCalledWith(
      expect.objectContaining({
        providerId: "gemini",
        modelId: "gemini-3.5-flash-lite",
        activate: true,
        privacyAcknowledged: true,
      }),
      expect.any(Function),
    );
  });
});
