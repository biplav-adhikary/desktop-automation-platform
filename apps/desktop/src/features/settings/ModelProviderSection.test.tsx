import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { ApiKeySummary, ProviderDescriptor } from "@/api/modelClient";
import {
  ModelConfigContext,
  type ModelConfigContextValue,
} from "@/features/models/ModelConfigProvider";
import { ModelProviderSection } from "./ModelProviderSection";

const CATALOG: ProviderDescriptor[] = [
  {
    providerId: "gemini",
    displayName: "Google Gemini",
    description: "Fast models with a free tier.",
    locality: "CLOUD",
    requiresApiKey: true,
    defaultBaseUrl: null,
    privacyDisclosure:
      "Relevant filenames and bounded excerpts are sent to Google Gemini.",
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
        costHint: "Free tier available",
        privacyNote: "Cloud API",
      },
    ],
  },
  {
    providerId: "ollama",
    displayName: "Ollama (Local)",
    description: "Run local models offline.",
    locality: "LOCAL",
    requiresApiKey: false,
    defaultBaseUrl: "http://127.0.0.1:11434",
    privacyDisclosure: "Runs 100% locally. No data leaves this device.",
    models: [
      {
        providerId: "ollama",
        modelId: "qwen2.5:7b",
        displayName: "Qwen 2.5 (7B)",
        capabilities: ["TEXT", "STRUCTURED_OUTPUT"],
        contextWindowTokens: 32_768,
        locality: "LOCAL",
        tier: "SUPPORTED",
        costHint: "Local / offline",
        privacyNote: "On-device",
      },
    ],
  },
];

function createMockContext(
  overrides: Partial<ModelConfigContextValue> = {},
): ModelConfigContextValue {
  const allApiKeys = overrides.allApiKeys ?? [];
  return {
    catalog: CATALOG,
    config: { active: null, configuredProviders: [], apiKeys: allApiKeys },
    activeModel: null,
    allApiKeys,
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
    getProviderKeys: (providerId) =>
      allApiKeys.filter((k) => k.providerId === providerId),
    getDefaultKeyForProvider: (providerId) => {
      const list = allApiKeys.filter((k) => k.providerId === providerId);
      return list.find((k) => k.isDefault) ?? list[0] ?? null;
    },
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

describe("ModelProviderSection", () => {
  it("requires cloud disclosure consent and API key for Gemini and clears key input after save", () => {
    const saveConfig = vi.fn((_payload, onSuccess?: () => void) => {
      onSuccess?.();
    });

    render(
      <ModelConfigContext.Provider value={createMockContext({ saveConfig })}>
        <ModelProviderSection platformHint="macos" />
      </ModelConfigContext.Provider>,
    );

    expect(screen.getByText(/Touch ID Ready · Locked/i)).toBeInTheDocument();

    const saveBtn = screen.getByRole("button", { name: /Save & Activate/i });
    expect(saveBtn).toBeDisabled();

    // Enter named key + secret without accepting cloud disclosure -> still disabled
    const nameInput = screen.getByLabelText(/Key Name/i);
    const keyInput = screen.getByLabelText(/API Key Secret/i);
    fireEvent.change(nameInput, { target: { value: "Personal Free Key" } });
    fireEvent.change(keyInput, { target: { value: "AIza-fake-test-key" } });
    expect(saveBtn).toBeDisabled();

    // Accept outbound cloud disclosure consent -> enabled
    const consentCheckbox = screen.getByLabelText(/I understand and consent/i);
    fireEvent.click(consentCheckbox);
    expect(saveBtn).toBeEnabled();

    fireEvent.click(saveBtn);
    expect(saveConfig).toHaveBeenCalledWith(
      expect.objectContaining({
        providerId: "gemini",
        modelId: "gemini-3.5-flash-lite",
        apiKey: "AIza-fake-test-key",
        keyLabel: "Personal Free Key",
        activate: true,
        privacyAcknowledged: true,
      }),
      expect.any(Function),
    );

    // Security invariant: add-key form closes and secret input is cleared from React state
    expect(screen.queryByLabelText(/API Key Secret/i)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Add API Key/i }));
    expect(
      (screen.getByLabelText(/API Key Secret/i) as HTMLInputElement).value,
    ).toBe("");
  });

  it("supports multiple named API keys, switching default, renaming, deleting, and locking session", () => {
    const savedKeys: ApiKeySummary[] = [
      {
        id: "key_personal01",
        providerId: "gemini",
        label: "Personal Free",
        keyHint: "AIza••••1111",
        secretRef: "llm.key.default.key_personal01",
        isDefault: true,
        createdAt: "2026-12-12T10:00:00Z",
        updatedAt: "2026-12-12T10:00:00Z",
      },
      {
        id: "key_work000002",
        providerId: "gemini",
        label: "Work Paid",
        keyHint: "AIza••••2222",
        secretRef: "llm.key.default.key_work000002",
        isDefault: false,
        createdAt: "2026-12-12T11:00:00Z",
        updatedAt: "2026-12-12T11:00:00Z",
      },
    ];

    const setDefaultApiKey = vi.fn();
    const renameApiKey = vi.fn();
    const deleteApiKey = vi.fn();
    const lockSession = vi.fn().mockResolvedValue(undefined);

    render(
      <ModelConfigContext.Provider
        value={createMockContext({
          allApiKeys: savedKeys,
          sessionStatus: {
            unlocked: true,
            biometryType: "touch_id",
            biometryAvailable: true,
            deviceAuthAvailable: true,
            cachedKeyCount: 1,
            storageMode: "macos_data_protection_keychain",
          },
          setDefaultApiKey,
          renameApiKey,
          deleteApiKey,
          lockSession,
        })}
      >
        <ModelProviderSection platformHint="macos" />
      </ModelConfigContext.Provider>,
    );

    expect(screen.getByText("Personal Free")).toBeInTheDocument();
    expect(screen.getByText("Work Paid")).toBeInTheDocument();

    // Switch default key
    fireEvent.click(screen.getByRole("button", { name: /Set Default/i }));
    expect(setDefaultApiKey).toHaveBeenCalledWith(
      "key_work000002",
      expect.any(Function),
    );

    // Inline rename
    fireEvent.click(screen.getByRole("button", { name: /Rename Work Paid/i }));
    const renameInput = screen.getByLabelText(/Rename API key/i);
    fireEvent.change(renameInput, { target: { value: "Work Production" } });
    fireEvent.click(screen.getByRole("button", { name: /^Save$/i }));
    expect(renameApiKey).toHaveBeenCalledWith(
      { keyId: "key_work000002", label: "Work Production" },
      expect.any(Function),
    );

    // Delete key
    fireEvent.click(
      screen.getByRole("button", { name: /Delete Personal Free/i }),
    );
    expect(deleteApiKey).toHaveBeenCalledWith(
      "key_personal01",
      expect.any(Function),
    );

    // Lock session cache
    fireEvent.click(screen.getByRole("button", { name: /Lock Now/i }));
    expect(lockSession).toHaveBeenCalledTimes(1);
  });

  it("allows activating local Ollama without API key or cloud consent", () => {
    const saveConfig = vi.fn();
    render(
      <ModelConfigContext.Provider value={createMockContext({ saveConfig })}>
        <ModelProviderSection platformHint="macos" />
      </ModelConfigContext.Provider>,
    );

    fireEvent.click(screen.getByRole("radio", { name: /Ollama/i }));
    expect(screen.getByText(/100% Local Inference/i)).toBeInTheDocument();

    const saveBtn = screen.getByRole("button", { name: /Save & Activate/i });
    expect(saveBtn).toBeEnabled();
    fireEvent.click(saveBtn);

    expect(saveConfig).toHaveBeenCalledWith(
      expect.objectContaining({
        providerId: "ollama",
        modelId: "qwen2.5:7b",
        apiKey: null,
        activate: true,
      }),
      expect.any(Function),
    );
  });

  it("syncs saved backend model accurately and persists model changes immediately after an API key is saved", () => {
    const savedKeys: ApiKeySummary[] = [
      {
        id: "key_personal01",
        providerId: "gemini",
        label: "Personal Free",
        keyHint: "AIza••••1111",
        secretRef: "llm.key.default.key_personal01",
        isDefault: true,
        createdAt: "2026-12-12T10:00:00Z",
        updatedAt: "2026-12-12T10:00:00Z",
      },
    ];
    const configuredGemini = {
      providerId: "gemini",
      displayName: "Google Gemini",
      modelId: "gemini-2.5-flash",
      locality: "CLOUD" as const,
      baseUrl: null,
      requiresApiKey: true,
      hasApiKey: true,
      active: true,
      privacyAcknowledged: true,
      privacyAcknowledgedAt: "2026-12-12T10:00:00Z",
      updatedAt: "2026-12-12T10:00:00Z",
      defaultKeyId: "key_personal01",
      defaultKeyLabel: "Personal Free",
      defaultKeyHint: "AIza••••1111",
      activeSecretRef: "llm.key.default.key_personal01",
      apiKeys: savedKeys,
    };

    const saveConfig = vi.fn((_payload, onSuccess?: () => void) => {
      onSuccess?.();
    });

    render(
      <ModelConfigContext.Provider
        value={createMockContext({
          allApiKeys: savedKeys,
          activeModel: configuredGemini,
          config: {
            active: configuredGemini,
            configuredProviders: [configuredGemini],
            apiKeys: savedKeys,
          },
          saveConfig,
        })}
      >
        <ModelProviderSection platformHint="macos" />
      </ModelConfigContext.Provider>,
    );

    const modelSelect = screen.getByLabelText(/^Model$/i) as HTMLSelectElement;
    // Reflects the backend-persisted model (not blindly models[0])
    expect(modelSelect.value).toBe("gemini-2.5-flash");

    // Switching to another curated model immediately persists to backend
    fireEvent.change(modelSelect, {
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

  it("displays Windows Hello badge when host reports windows_hello biometry", () => {
    render(
      <ModelConfigContext.Provider
        value={createMockContext({
          sessionStatus: {
            unlocked: false,
            biometryType: "windows_hello",
            biometryAvailable: true,
            deviceAuthAvailable: true,
            cachedKeyCount: 0,
            storageMode: "windows_credential_manager",
          },
        })}
      >
        <ModelProviderSection platformHint="windows" />
      </ModelConfigContext.Provider>,
    );

    expect(
      screen.getByText(/Windows Hello Ready · Locked/i),
    ).toBeInTheDocument();
  });
});
