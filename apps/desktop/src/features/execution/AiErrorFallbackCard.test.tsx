import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type {
  ConfiguredProviderSummary,
  ProviderDescriptor,
} from "@/api/modelClient";
import {
  ModelConfigContext,
  type ModelConfigContextValue,
} from "@/features/models/ModelConfigProvider";
import {
  AiErrorFallbackCard,
  classifyAiFailureMood,
  isAiModelError,
} from "./AiErrorFallbackCard";

const CATALOG: ProviderDescriptor[] = [
  {
    providerId: "gemini",
    displayName: "Google Gemini",
    description: "Fast models.",
    locality: "CLOUD",
    requiresApiKey: true,
    defaultBaseUrl: null,
    privacyDisclosure: "Cloud disclosure.",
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
        modelId: "gemini-4-hydrogen",
        displayName: "Gemini 4 Hydrogen",
        capabilities: ["TEXT", "STRUCTURED_OUTPUT"],
        contextWindowTokens: 1_000_000,
        locality: "CLOUD",
        tier: "SUPPORTED",
        costHint: "Preview",
        privacyNote: "Cloud API",
      },
    ],
  },
];

const ACTIVE_MODEL: ConfiguredProviderSummary = {
  providerId: "gemini",
  displayName: "Google Gemini",
  modelId: "gemini-4-hydrogen",
  locality: "CLOUD",
  baseUrl: null,
  requiresApiKey: true,
  hasApiKey: true,
  active: true,
  privacyAcknowledged: true,
  privacyAcknowledgedAt: "2026-12-12T10:00:00Z",
  updatedAt: "2026-12-12T10:00:00Z",
};

function createMockContext(
  overrides: Partial<ModelConfigContextValue> = {},
): ModelConfigContextValue {
  return {
    catalog: CATALOG,
    config: {
      active: ACTIVE_MODEL,
      configuredProviders: [ACTIVE_MODEL],
      apiKeys: [],
    },
    activeModel: ACTIVE_MODEL,
    allApiKeys: [],
    loading: false,
    sessionStatus: null,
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

describe("AiErrorFallbackCard", () => {
  it("classifies AI rate limits, 503 high demand, timeouts, and auth errors", () => {
    expect(isAiModelError({ code: "MODEL_RATE_LIMITED", message: "429" })).toBe(
      true,
    );
    expect(
      isAiModelError({ code: "INTERNAL_ERROR", message: "disk full" }),
    ).toBe(false);
    expect(
      classifyAiFailureMood({
        code: "MODEL_RATE_LIMITED",
        message: "429 quota reached",
      }),
    ).toBe("rate_limited");
    expect(
      classifyAiFailureMood({
        code: "MODEL_UNAVAILABLE",
        message: "503 high demand",
      }),
    ).toBe("overloaded");
    expect(
      classifyAiFailureMood({
        code: "MODEL_UNAVAILABLE",
        message: "request timed out",
      }),
    ).toBe("timeout");
    expect(
      classifyAiFailureMood({
        code: "MODEL_AUTH_FAILED",
        message: "invalid key",
      }),
    ).toBe("auth");
  });

  it("renders animated rate-limit fallback with cooldown, inline model switcher, retry, and collapsible details", () => {
    const saveConfig = vi.fn((_payload, onSuccess?: () => void) => {
      onSuccess?.();
    });
    const onRetry = vi.fn();
    const onOpenSettings = vi.fn();

    render(
      <ModelConfigContext.Provider value={createMockContext({ saveConfig })}>
        <AiErrorFallbackCard
          error={{
            code: "MODEL_RATE_LIMITED",
            message: "Google Gemini rate limit or free-tier quota was reached.",
            recoveryHint: "Switch to gemini-3.5-flash-lite.",
          }}
          onRetry={onRetry}
          onOpenSettings={onOpenSettings}
        />
      </ModelConfigContext.Provider>,
    );

    expect(
      screen.getByText(/Whoa — the AI highway is jammed!/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/Suggested cooldown:/i)).toBeInTheDocument();

    // Switch model directly inside fallback card
    const select = screen.getByLabelText(
      /Switch AI model to recover/i,
    ) as HTMLSelectElement;
    fireEvent.change(select, { target: { value: "gemini-3.5-flash-lite" } });
    expect(saveConfig).toHaveBeenCalledWith(
      expect.objectContaining({
        providerId: "gemini",
        modelId: "gemini-3.5-flash-lite",
        activate: true,
      }),
      expect.any(Function),
    );
    expect(
      screen.getByText(/Saved Gemini 3.5 Flash-Lite/i),
    ).toBeInTheDocument();

    // Retry Now + Provider & Keys buttons
    fireEvent.click(screen.getByRole("button", { name: /Retry Now/i }));
    expect(onRetry).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole("button", { name: /Provider & Keys/i }));
    expect(onOpenSettings).toHaveBeenCalledTimes(1);

    // Technical details toggle
    expect(screen.queryByText(/MODEL_RATE_LIMITED/)).toBeNull();
    fireEvent.click(
      screen.getByRole("button", { name: /Show technical details/i }),
    );
    expect(screen.getByText(/MODEL_RATE_LIMITED/)).toBeInTheDocument();
  });
});
