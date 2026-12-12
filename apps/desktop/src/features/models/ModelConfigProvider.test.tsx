import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import * as modelClient from "@/api/modelClient";
import { ModelConfigProvider, useModelConfig } from "./ModelConfigProvider";

function Harness() {
  const { sessionStatus, allApiKeys, authNotice, ensureCredentialsUnlocked } =
    useModelConfig();
  return (
    <div>
      <span data-testid="unlocked">
        {sessionStatus?.unlocked ? "yes" : "no"}
      </span>
      <span data-testid="keys-count">{allApiKeys.length}</span>
      <span data-testid="notice">{authNotice ?? ""}</span>
      <button
        type="button"
        onClick={() =>
          void ensureCredentialsUnlocked({
            reason: "Unlock Gemini key to run AI Folder Organizer",
            providerId: "gemini",
            requiresApiKey: true,
          })
        }
      >
        Launch AI Workflow
      </button>
    </div>
  );
}

function renderProvider() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <ModelConfigProvider backendHealthy={true} tauriAvailable={true}>
        <Harness />
      </ModelConfigProvider>
    </QueryClientProvider>,
  );
}

describe("ModelConfigProvider", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    vi.spyOn(modelClient, "getModelCatalog").mockResolvedValue([]);
    vi.spyOn(modelClient, "getModelConfig").mockResolvedValue({
      active: null,
      configuredProviders: [],
      apiKeys: [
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
      ],
    });
    vi.spyOn(modelClient, "getCredentialSessionStatus").mockResolvedValue({
      unlocked: false,
      biometryType: "touch_id",
      biometryAvailable: true,
      deviceAuthAvailable: true,
      cachedKeyCount: 0,
      storageMode: "macos_data_protection_keychain",
    });
  });

  it("never prompts on boot and unlocks lazily once per session when launching an AI workflow", async () => {
    const unlockSpy = vi
      .spyOn(modelClient, "unlockCredentialSession")
      .mockResolvedValue({
        unlocked: true,
        biometryType: "touch_id",
        biometryAvailable: true,
        deviceAuthAvailable: true,
        cachedKeyCount: 1,
        storageMode: "macos_data_protection_keychain",
      });

    renderProvider();

    // Boot must NEVER trigger biometric unlock
    await waitFor(() => {
      expect(screen.getByTestId("unlocked").textContent).toBe("no");
      expect(screen.getByTestId("keys-count").textContent).toBe("1");
    });
    expect(unlockSpy).not.toHaveBeenCalled();

    // First workflow launch triggers Touch ID once with the default key's secretRef
    fireEvent.click(
      screen.getByRole("button", { name: /Launch AI Workflow/i }),
    );
    await waitFor(() =>
      expect(screen.getByTestId("unlocked").textContent).toBe("yes"),
    );
    expect(unlockSpy).toHaveBeenCalledTimes(1);
    expect(unlockSpy).toHaveBeenCalledWith({
      reason: "Unlock Gemini key to run AI Folder Organizer",
      secretRef: "llm.key.default.key_personal01",
    });

    // Second workflow launch reuses cached session without re-prompting
    fireEvent.click(
      screen.getByRole("button", { name: /Launch AI Workflow/i }),
    );
    expect(unlockSpy).toHaveBeenCalledTimes(1);
  });

  it("surfaces a clean notice when Touch ID authorization is canceled", async () => {
    vi.spyOn(modelClient, "unlockCredentialSession").mockRejectedValue(
      new Error("Touch ID / password authorization was canceled."),
    );

    renderProvider();

    await waitFor(() =>
      expect(screen.getByTestId("unlocked").textContent).toBe("no"),
    );

    fireEvent.click(
      screen.getByRole("button", { name: /Launch AI Workflow/i }),
    );
    await waitFor(() =>
      expect(screen.getByTestId("notice").textContent).toMatch(/canceled/i),
    );
    expect(screen.getByTestId("unlocked").textContent).toBe("no");
  });
});
