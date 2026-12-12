import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { ProviderDescriptor } from "@/api/modelClient";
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

describe("ModelProviderSection", () => {
  it("requires cloud disclosure consent and API key for Gemini and clears key input after save", () => {
    const onSave = vi.fn((_payload, onSuccess?: () => void) => {
      onSuccess?.();
    });

    render(
      <ModelProviderSection
        catalog={CATALOG}
        config={{ active: null, configuredProviders: [] }}
        loading={false}
        saving={false}
        deletingKey={false}
        testing={false}
        saveError={null}
        testResult={null}
        testError={null}
        platformHint="macos"
        onSave={onSave}
        onDeleteKey={vi.fn()}
        onTestConnection={vi.fn()}
      />,
    );

    const saveBtn = screen.getByRole("button", { name: /Save & Activate/i });
    expect(saveBtn).toBeDisabled();

    // Enter API key without accepting cloud disclosure -> still disabled
    const keyInput = screen.getByLabelText(/Google Gemini API Key/i);
    fireEvent.change(keyInput, { target: { value: "AIza-fake-test-key" } });
    expect(saveBtn).toBeDisabled();

    // Accept outbound cloud disclosure consent -> enabled
    const consentCheckbox = screen.getByRole("checkbox");
    fireEvent.click(consentCheckbox);
    expect(saveBtn).toBeEnabled();

    fireEvent.click(saveBtn);
    expect(onSave).toHaveBeenCalledWith(
      expect.objectContaining({
        providerId: "gemini",
        modelId: "gemini-2.5-flash",
        apiKey: "AIza-fake-test-key",
        activate: true,
        privacyAcknowledged: true,
      }),
      expect.any(Function),
    );

    // Key input must be wiped from React state after saving to Keychain
    expect((keyInput as HTMLInputElement).value).toBe("");
  });

  it("allows activating local Ollama without API key or cloud consent", () => {
    const onSave = vi.fn();
    render(
      <ModelProviderSection
        catalog={CATALOG}
        config={{ active: null, configuredProviders: [] }}
        loading={false}
        saving={false}
        deletingKey={false}
        testing={false}
        saveError={null}
        testResult={null}
        testError={null}
        platformHint="macos"
        onSave={onSave}
        onDeleteKey={vi.fn()}
        onTestConnection={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole("radio", { name: /Ollama/i }));
    expect(screen.getByText(/100% Local Inference/i)).toBeInTheDocument();

    const saveBtn = screen.getByRole("button", { name: /Save & Activate/i });
    expect(saveBtn).toBeEnabled();
    fireEvent.click(saveBtn);

    expect(onSave).toHaveBeenCalledWith(
      expect.objectContaining({
        providerId: "ollama",
        modelId: "qwen2.5:7b",
        apiKey: null,
        activate: true,
      }),
      expect.any(Function),
    );
  });
});
