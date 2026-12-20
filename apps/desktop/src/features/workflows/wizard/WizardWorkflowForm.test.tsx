import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import type { ReactNode } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import * as backendClient from "@/api/backendClient";
import type { WorkflowPackage } from "@/api/workflowClient";
import { useAppStore } from "@/stores/useAppStore";
import { WizardWorkflowForm } from "./WizardWorkflowForm";

vi.mock("@/api/backendClient", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/api/backendClient")>();
  return {
    ...actual,
    isTauriRuntime: () => true,
    captureWindowAxSnapshot: vi.fn().mockResolvedValue({
      snapshotId: "snap_1",
      appName: "Safari",
      bundleId: "com.apple.Safari",
      windowTitle: "Captured Product Tab",
      charCount: 1420,
      redactedItemCount: 0,
      sparseTextWarning: false,
      sensitiveWarning: false,
      sensitiveReason: null,
      capturedAt: "2026-12-18T10:00:00Z",
    }),
    listObservableWindows: vi.fn().mockResolvedValue([
      {
        windowId: 101,
        pid: 901,
        bundleId: "com.apple.Safari",
        appName: "Safari",
        title: "MacBook Pro 14 — Apple",
        isFocused: false,
        isMinimized: false,
        sensitiveWarning: false,
        sensitiveReason: null,
      },
      {
        windowId: 102,
        pid: 902,
        bundleId: "com.google.Chrome",
        appName: "Google Chrome",
        title: "Dell XPS 14 — Best Buy",
        isFocused: false,
        isMinimized: false,
        sensitiveWarning: false,
        sensitiveReason: null,
      },
    ]),
    openPermissionSettings: vi.fn().mockResolvedValue(undefined),
  };
});

const COMPARE_WORKFLOW: WorkflowPackage = {
  id: "compare-and-decide",
  version: "1.0.0",
  schemaVersion: "1.0",
  name: "Cross-Window Compare & Decide",
  description: "Compare tabs, windows, and files.",
  category: "decisions",
  executionMode: "AI_POWERED",
  connectivity: "EITHER",
  reversibility: "REVERSIBLE",
  inputSchema: {
    uiLayout: "WIZARD",
    pages: [
      {
        id: "category",
        title: "What are you comparing?",
        subtitle: "Pick category",
        fieldNames: ["decisionCategory"],
      },
      {
        id: "sources",
        title: "Choose tabs, windows & files",
        subtitle: "Pick 2 to 8 sources",
        fieldNames: [
          "selectedWindowIds",
          "snappedSnapshotIds",
          "attachedFiles",
        ],
      },
      {
        id: "preferences",
        title: "Priorities & report style",
        subtitle: "Tune output",
        fieldNames: ["priorities", "userNotes", "reportStyle"],
      },
    ],
    fields: [],
  },
  requiredCapabilities: ["native.ax.inspect@1"],
  interactionConstraints: {
    allowedStrategies: ["HEADLESS", "OBSERVATION", "ACCESSIBILITY"],
    allowVisualControl: false,
    pathScopeInputFields: ["attachedFiles"],
    allowedAppBundleIds: [],
  },
};

function renderWithQuery(node: ReactNode) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={client}>{node}</QueryClientProvider>,
  );
}

describe("WizardWorkflowForm", () => {
  beforeEach(() => {
    cleanup();
    vi.clearAllMocks();
    useAppStore.setState({
      snapDelaySeconds: 3,
      snapFeedbackEnabled: true,
    });
  });

  it("guides through 3 pages, enforces 2-source minimum, warns on banking, and submits Creative/Light payload", async () => {
    const onSubmit = vi.fn();

    renderWithQuery(
      <WizardWorkflowForm
        workflow={COMPARE_WORKFLOW}
        submitting={false}
        platformHint="macos"
        accessibilityGranted={true}
        resolvedTheme="light"
        onCancel={vi.fn()}
        onSubmit={onSubmit}
      />,
    );

    // Page 1: Click Travel & Stays category card to advance cleanly to Page 2
    fireEvent.click(screen.getByText("Travel & Stays"));

    // Page 2: Banking/payment safety warning is visible, Next disabled with 0 sources
    expect(
      await screen.findByText(
        /Never share banking, payment, checkout, or password-manager screens/i,
      ),
    ).toBeInTheDocument();

    const nextBtn = screen.getByRole("button", { name: /Next: Priorities/i });
    expect(nextBtn).toBeDisabled();

    // Wait for live windows list and select 2 windows
    const safariRow = await screen.findByText("MacBook Pro 14 — Apple");
    const chromeRow = screen.getByText("Dell XPS 14 — Best Buy");
    fireEvent.click(safariRow);
    fireEvent.click(chromeRow);

    expect(nextBtn).toBeEnabled();
    fireEvent.click(nextBtn);

    // Page 3: Verify small-model note on Creative mode and submit
    expect(
      await screen.findByText(/smaller\/local models may break layout/i),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByText(/Creative · Rich & Visual/i));

    fireEvent.change(
      screen.getByLabelText(/Notes, Budget Ceiling or Specific Questions/i),
      { target: { value: "Prefer longest battery life under $1,800." } },
    );

    fireEvent.click(screen.getByRole("button", { name: /Compare 2 Sources/i }));

    expect(onSubmit).toHaveBeenCalledTimes(1);
    expect(onSubmit).toHaveBeenCalledWith(
      expect.objectContaining({
        workflowId: "compare-and-decide",
        allowVisualControl: false,
        inputs: expect.objectContaining({
          decisionCategory: "TRAVEL",
          selectedWindowIds: [101, 102],
          reportStyle: "CREATIVE",
          themeMode: "LIGHT",
          userNotes: "Prefer longest battery life under $1,800.",
        }),
        grantedScope: expect.objectContaining({
          allowedAppBundleIds: ["com.apple.Safari", "com.google.Chrome"],
        }),
      }),
    );
  });

  it("enables live windows and Snap Active Tab with Windows browser hints on Windows", async () => {
    renderWithQuery(
      <WizardWorkflowForm
        workflow={COMPARE_WORKFLOW}
        submitting={false}
        platformHint="windows"
        accessibilityGranted={true}
        resolvedTheme="dark"
        onCancel={vi.fn()}
        onSubmit={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByText("Shopping & Purchases"));
    expect(
      await screen.findByText(/Edge, Chrome, or Firefox/i),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /Snap Active Tab/i }),
    ).toBeInTheDocument();
    expect(screen.getByText("Open Desktop Windows")).toBeInTheDocument();
  });

  it("shows macOS & Windows live window notice gracefully on Linux", async () => {
    renderWithQuery(
      <WizardWorkflowForm
        workflow={COMPARE_WORKFLOW}
        submitting={false}
        platformHint="linux"
        resolvedTheme="dark"
        onCancel={vi.fn()}
        onSubmit={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByText("Shopping & Purchases"));
    expect(
      await screen.findByText(
        /Live window observation is available on macOS & Windows/i,
      ),
    ).toBeInTheDocument();
  });

  it("lets the user configure capture delay timer presets and mute toggle for Snap Active Tab", async () => {
    renderWithQuery(
      <WizardWorkflowForm
        workflow={COMPARE_WORKFLOW}
        submitting={false}
        platformHint="macos"
        accessibilityGranted={true}
        resolvedTheme="dark"
        onCancel={vi.fn()}
        onSubmit={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByText("Shopping & Purchases"));
    expect(
      await screen.findByRole("group", { name: /Capture delay timer/i }),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "5s" }));
    expect(
      screen.getByText(/during the 5s countdown, and repeat/i),
    ).toBeInTheDocument();

    const feedbackToggle = screen.getByRole("button", {
      name: /Toggle capture feedback sound and flash/i,
    });
    expect(feedbackToggle).toHaveAttribute("aria-pressed", "true");
    fireEvent.click(feedbackToggle);
    expect(feedbackToggle).toHaveAttribute("aria-pressed", "false");

    fireEvent.click(screen.getByRole("button", { name: /Snap Active Tab/i }));

    await waitFor(() => {
      expect(backendClient.captureWindowAxSnapshot).toHaveBeenCalledWith({
        captureFocused: true,
        delayMs: 5000,
        feedbackEnabled: false,
      });
    });

    expect(await screen.findByText("Captured Product Tab")).toBeInTheDocument();
  });
});
