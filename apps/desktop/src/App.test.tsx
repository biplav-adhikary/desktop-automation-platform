import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { MotionConfig } from "motion/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import * as backendClient from "@/api/backendClient";
import * as modelClient from "@/api/modelClient";
import * as workflowClient from "@/api/workflowClient";
import { TooltipProvider } from "@/components/ui/tooltip";
import { DynamicWorkflowForm } from "@/features/workflows/DynamicWorkflowForm";
import {
  detectPlatformOs,
  formatShortcutKey,
  getPlatformInfo,
} from "@/lib/platform";
import { INITIAL_APP_STORE_STATE, useAppStore } from "@/stores/useAppStore";
import App from "./App";

const SAMPLE_WORKFLOWS: workflowClient.WorkflowSummary[] = [
  {
    id: "workspace-organizer",
    version: "1.0.0",
    name: "Smart Workspace Organizer",
    description: "Organize downloads with local tags and duplicate checks.",
    category: "cleanup",
    executionMode: "DETERMINISTIC",
    connectivity: "OFFLINE_CAPABLE",
    reversibility: "REVERSIBLE",
    requiredCapabilities: [
      "native.fs.scan@1",
      "runtime.organization.apply_plan@1",
    ],
  },
  {
    id: "compare-and-decide",
    version: "1.0.0",
    name: "Cross-Window Compare & Decide",
    description:
      "Compare tabs, open windows, and local documents side by side.",
    category: "decisions",
    executionMode: "AI_POWERED",
    connectivity: "EITHER",
    reversibility: "REVERSIBLE",
    requiredCapabilities: ["native.ax.inspect@1", "llm.reason@1"],
  },
];

const SAMPLE_WORKFLOW_PACKAGE: workflowClient.WorkflowPackage = {
  id: "ai-doc-brief",
  version: "1.0.0",
  schemaVersion: "1.0.0",
  name: "Document Brief Builder",
  description: "Inspect a target folder and reference file to build a brief.",
  category: "work",
  executionMode: "AI_POWERED",
  connectivity: "EITHER",
  reversibility: "REVERSIBLE",
  inputSchema: {
    fields: [
      {
        name: "targetDirectory",
        label: "Target Folder",
        type: "DIRECTORY",
        required: true,
        description: "Directory to inspect.",
      },
      {
        name: "templateFile",
        label: "Template File",
        type: "FILE",
        required: false,
        description: "Optional template file to reference.",
      },
    ],
  },
  requiredCapabilities: ["native.fs.scan@1"],
  interactionConstraints: {
    allowedStrategies: ["HEADLESS"],
    allowVisualControl: false,
    allowedAppBundleIds: [],
    pathScopeInputFields: ["targetDirectory", "templateFile"],
  },
};

function mockNavigatorPlatform(platform: string, userAgent = "") {
  Object.defineProperty(window.navigator, "platform", {
    configurable: true,
    value: platform,
  });
  Object.defineProperty(window.navigator, "userAgent", {
    configurable: true,
    value: userAgent,
  });
}

function renderApp() {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <MotionConfig reducedMotion="user">
        <TooltipProvider>
          <App />
        </TooltipProvider>
      </MotionConfig>
    </QueryClientProvider>,
  );
}

describe("platform helpers", () => {
  it("resolves macOS, Windows, and Linux metadata and shortcuts accurately", () => {
    expect(detectPlatformOs("macos")).toBe("macos");
    expect(detectPlatformOs("Darwin")).toBe("macos");
    expect(detectPlatformOs("windows")).toBe("windows");
    expect(detectPlatformOs("linux")).toBe("linux");

    const mac = getPlatformInfo("macos");
    expect(mac.isMac).toBe(true);
    expect(mac.osName).toBe("macOS");
    expect(mac.shortcutKey("K")).toBe("⌘K");
    expect(mac.credentialStoreName).toBe("macOS Keychain");
    expect(mac.exampleFolderPath).toBe("/Users/you/Downloads");
    expect(mac.exampleFilePath).toContain("/Users/you/");

    const win = getPlatformInfo("windows");
    expect(win.isWindows).toBe(true);
    expect(win.osName).toBe("Windows");
    expect(win.shortcutKey("K")).toBe("Ctrl+K");
    expect(win.shortcutKey("\\")).toBe("Ctrl+\\");
    expect(win.credentialStoreName).toBe("Windows Credential Manager");
    expect(win.exampleFolderPath).toBe("C:\\Users\\you\\Downloads");
    expect(win.exampleFilePath).toContain("C:\\Users\\you\\");

    const linux = getPlatformInfo("linux");
    expect(linux.isLinux).toBe(true);
    expect(linux.shortcutKey("K")).toBe("Ctrl+K");
    expect(linux.credentialStoreName).toBe("system keyring");
    expect(linux.exampleFolderPath).toBe("/home/you/Downloads");
    expect(formatShortcutKey("K", "linux")).toBe("Ctrl+K");
  });
});

describe("App", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    window.localStorage.clear();
    window.history.replaceState({}, "", "/");
    document.documentElement.classList.remove("dark", "light");
    mockNavigatorPlatform(
      "MacIntel",
      "Mozilla/5.0 (Macintosh; Intel Mac OS X)",
    );
    useAppStore.setState({ ...INITIAL_APP_STORE_STATE });
    vi.spyOn(modelClient, "getModelCatalog").mockResolvedValue([]);
    vi.spyOn(modelClient, "getModelConfig").mockResolvedValue({
      active: null,
      configuredProviders: [],
      apiKeys: [],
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

  it("shows stable, broadened onboarding across all 3 steps and transitions to Home on Skip", async () => {
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(false);

    renderApp();

    // Step 1: broadened platform copy (files, documents, research, cross-app routines)
    expect(
      screen.getByText(/Workflow-first desktop automation/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/files, documents, research, and cross-app routines/i),
    ).toBeInTheDocument();
    expect(screen.getByText("Rule-Based")).toBeInTheDocument();
    expect(screen.getByText(/Settings → Welcome Tour/i)).toBeInTheDocument();

    // Step 2: Trust & Safety
    fireEvent.click(screen.getByRole("button", { name: /Get Started/i }));
    expect(
      await screen.findByText(
        /Built for trust\. Transparent and reversible\./i,
      ),
    ).toBeInTheDocument();

    // Step 3: Readiness — broadened workflow copy (no file-organizer-only wording)
    fireEvent.click(screen.getByRole("button", { name: /Continue/i }));
    expect(
      await screen.findByText(/Built-In Local Workflows/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        /Rule-based and AI-powered workflows ready to configure/i,
      ),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(/Smart Workspace Organizer & Folder Audit/i),
    ).toBeNull();

    // Back works and Skip transitions to Home
    fireEvent.click(screen.getByRole("button", { name: /Back/i }));
    expect(
      await screen.findByText(
        /Built for trust\. Transparent and reversible\./i,
      ),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Skip tour" }));

    expect(
      screen.getByRole("heading", { name: "Workflows" }),
    ).toBeInTheDocument();
    expect(useAppStore.getState().onboardingCompleted).toBe(true);
  });

  it("renders Windows-conditional labels and Ctrl shortcuts when running on Windows", async () => {
    mockNavigatorPlatform("Win32", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
    useAppStore.setState({
      ...INITIAL_APP_STORE_STATE,
      onboardingCompleted: true,
    });
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(false);

    renderApp();

    // Sidebar and Home header show Ctrl+K rather than ⌘K
    expect(screen.getAllByText("Ctrl+K").length).toBeGreaterThanOrEqual(1);
    expect(screen.queryByText("⌘K")).toBeNull();
    expect(screen.queryByText(/your Mac/i)).toBeNull();

    // Command palette shows Ctrl+\ for Toggle Sidebar and navigates to Settings
    fireEvent.keyDown(window, { key: "k", ctrlKey: true });
    expect(await screen.findByText("Ctrl+\\")).toBeInTheDocument();
    expect(screen.queryByText("⌘\\")).toBeNull();
    fireEvent.click(screen.getByText("Go to Settings"));

    // Settings references Windows Credential Manager instead of macOS Keychain
    expect(
      await screen.findByText(
        /AI Model Providers & Windows Credential Manager/i,
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText(/macOS Keychain/i)).toBeNull();

    // System view avoids macOS-only headers on Windows
    fireEvent.click(screen.getByRole("button", { name: "System" }));
    expect(
      screen.getByText(/Windows Native Execution Layer/i),
    ).toBeInTheDocument();
    expect(screen.queryByText(/macOS Native Execution Layer/i)).toBeNull();
  });

  it("toggles Light and Dark theme classes on documentElement from Settings", () => {
    useAppStore.setState({
      ...INITIAL_APP_STORE_STATE,
      onboardingCompleted: true,
      theme: "dark",
    });
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(false);

    renderApp();

    expect(document.documentElement.classList.contains("dark")).toBe(true);
    expect(document.documentElement.classList.contains("light")).toBe(false);

    fireEvent.click(screen.getByRole("button", { name: "Settings" }));
    fireEvent.click(screen.getByRole("radio", { name: "Light" }));

    expect(useAppStore.getState().theme).toBe("light");
    expect(document.documentElement.classList.contains("light")).toBe(true);
    expect(document.documentElement.classList.contains("dark")).toBe(false);

    fireEvent.click(screen.getByRole("radio", { name: "Dark" }));

    expect(useAppStore.getState().theme).toBe("dark");
    expect(document.documentElement.classList.contains("dark")).toBe(true);
    expect(document.documentElement.classList.contains("light")).toBe(false);
  });

  it("renders a graceful empty state in WorkflowConfigView when no workflow is selected", () => {
    useAppStore.setState({
      ...INITIAL_APP_STORE_STATE,
      onboardingCompleted: true,
      activeView: "config",
      selectedWorkflowId: null,
    });
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(false);

    renderApp();

    expect(screen.getByText("Workflow unavailable")).toBeInTheDocument();
    const backButtons = screen.getAllByRole("button", {
      name: /Back to Workflows/i,
    });
    fireEvent.click(backButtons[0]!);
    expect(
      screen.getByRole("heading", { name: "Workflows" }),
    ).toBeInTheDocument();
  });

  it("renders huge workflow widgets with Rule-Based labels, default fallback thumbnails, and supports ⌘K palette", async () => {
    useAppStore.setState({
      ...INITIAL_APP_STORE_STATE,
      onboardingCompleted: true,
    });

    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(true);
    const setWindowThemeSpy = vi
      .spyOn(backendClient, "setWindowTheme")
      .mockResolvedValue(undefined);
    const openLogsSpy = vi
      .spyOn(backendClient, "openLogsFolder")
      .mockResolvedValue(undefined);
    vi.spyOn(backendClient, "getBackendStatus").mockResolvedValue({
      state: "Healthy",
      port: 18080,
      managedProcess: true,
      lastCheckedAt: "2026-12-11T10:00:00Z",
      health: {
        status: "UP",
        service: "orchestrator",
        version: "0.1.0",
        timestamp: "2026-12-11T10:00:00Z",
      },
      error: null,
    });
    vi.spyOn(backendClient, "subscribeBackendStatus").mockResolvedValue(
      () => {},
    );
    vi.spyOn(backendClient, "getEngineStatus").mockResolvedValue({
      nativeConnected: true,
      permissions: {
        platform: "macos",
        accessibilityGranted: true,
        screenRecordingGranted: false,
      },
      controlLock: {
        locked: true,
        executionId: "exec_lock_1",
        reason: "Visual fallback",
        interrupted: false,
        expiresInMs: 5000,
      },
      capabilities: [],
    });
    vi.spyOn(workflowClient, "listWorkflows").mockResolvedValue(
      SAMPLE_WORKFLOWS,
    );
    vi.spyOn(workflowClient, "listExecutions").mockResolvedValue([]);
    vi.spyOn(workflowClient, "getSuggestedFolders").mockResolvedValue([
      { label: "Downloads", path: "/Users/alice/Downloads" },
    ]);

    renderApp();

    // Renders both custom widget and AI-powered workflow widget
    expect(
      await screen.findByText("Smart Workspace Organizer"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Cross-Window Compare & Decide"),
    ).toBeInTheDocument();

    // User-friendly "Rule-Based" and unified "AI-Powered" labels replace Deterministic/Hybrid
    expect(screen.getAllByText("Rule-Based").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("AI-Powered").length).toBeGreaterThanOrEqual(1);
    expect(screen.queryByText(/^Deterministic$/i)).toBeNull();
    expect(screen.queryByText(/^Hybrid$/i)).toBeNull();

    // Global Control Lock banner is surfaced when controlLock.locked === true
    expect(
      await screen.findByText(/Exclusive Desktop Control Active/i),
    ).toBeInTheDocument();

    // Domain category filter narrows catalogue to Cleanup workflows
    const categoryBar = screen.getByRole("group", {
      name: /Filter workflows by category/i,
    });
    fireEvent.click(
      within(categoryBar).getByRole("button", { name: /Cleanup/i }),
    );
    expect(screen.getByText("Smart Workspace Organizer")).toBeInTheDocument();
    expect(screen.queryByText("Cross-Window Compare & Decide")).toBeNull();

    // Reset back to All Topics
    fireEvent.click(
      within(categoryBar).getByRole("button", { name: /All Topics/i }),
    );
    expect(
      screen.getByText("Cross-Window Compare & Decide"),
    ).toBeInTheDocument();

    // Native window chrome syncs immediately with the active theme
    expect(setWindowThemeSpy).toHaveBeenCalledWith("dark");

    // ⌘K opens the Command Palette and exposes Open Logs Folder
    fireEvent.keyDown(window, { key: "k", metaKey: true });
    expect(
      await screen.findByPlaceholderText(/Search workflows, runs, or actions/i),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByText("Open Logs Folder"));
    await waitFor(() => {
      expect(openLogsSpy).toHaveBeenCalledTimes(1);
    });
  });

  it("allows replaying onboarding from Settings", async () => {
    useAppStore.setState({
      ...INITIAL_APP_STORE_STATE,
      onboardingCompleted: true,
    });
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(false);

    renderApp();

    fireEvent.click(screen.getByRole("button", { name: "Settings" }));
    expect(
      screen.getByRole("heading", { name: "Settings" }),
    ).toBeInTheDocument();

    fireEvent.click(
      screen.getByRole("button", { name: /Replay Welcome Tour/i }),
    );
    await waitFor(() => {
      expect(
        screen.getByText(/Workflow-first desktop automation/i),
      ).toBeInTheDocument();
    });
  });

  it("bypasses onboarding in ?fixture=1 sandbox mode", () => {
    window.history.replaceState({}, "", "/?fixture=1");
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(false);

    renderApp();

    expect(
      screen.getByText("Execution Engine Test Fixture"),
    ).toBeInTheDocument();
  });
});

describe("DynamicWorkflowForm Browse integration", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it("renders OS-aware placeholders and populates DIRECTORY and FILE fields via native Browse without losing edits on rerender", async () => {
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(true);
    const pickDirSpy = vi
      .spyOn(workflowClient, "pickDirectory")
      .mockResolvedValue("C:\\Users\\alice\\Projects");
    const pickFileSpy = vi
      .spyOn(workflowClient, "pickFile")
      .mockResolvedValue("C:\\Users\\alice\\brief.md");

    const { rerender } = render(
      <TooltipProvider>
        <DynamicWorkflowForm
          workflow={SAMPLE_WORKFLOW_PACKAGE}
          suggestedFolders={[]}
          submitting={false}
          platformHint="windows"
          onCancel={vi.fn()}
          onSubmit={vi.fn()}
        />
      </TooltipProvider>,
    );

    const folderInput = screen.getByRole("textbox", { name: /Target Folder/i });
    const fileInput = screen.getByRole("textbox", { name: /Template File/i });

    expect(folderInput).toHaveAttribute(
      "placeholder",
      "C:\\Users\\you\\Downloads",
    );
    expect(fileInput).toHaveAttribute(
      "placeholder",
      "C:\\Users\\you\\Documents\\notes.pdf",
    );

    const browseDirBtn = screen.getByRole("button", {
      name: "Browse Target Folder",
    });
    const browseFileBtn = screen.getByRole("button", {
      name: "Browse Template File",
    });
    expect(browseDirBtn).not.toBeDisabled();
    expect(browseFileBtn).not.toBeDisabled();

    fireEvent.click(browseDirBtn);
    await waitFor(() => {
      expect(pickDirSpy).toHaveBeenCalledTimes(1);
      expect(folderInput).toHaveValue("C:\\Users\\alice\\Projects");
    });

    fireEvent.click(browseFileBtn);
    await waitFor(() => {
      expect(pickFileSpy).toHaveBeenCalledTimes(1);
      expect(fileInput).toHaveValue("C:\\Users\\alice\\brief.md");
    });

    // Rerendering with a fresh suggestedFolders array must NOT wipe user-picked paths
    rerender(
      <TooltipProvider>
        <DynamicWorkflowForm
          workflow={SAMPLE_WORKFLOW_PACKAGE}
          suggestedFolders={[
            { label: "Downloads", path: "C:\\Users\\alice\\Downloads" },
          ]}
          submitting={false}
          platformHint="windows"
          onCancel={vi.fn()}
          onSubmit={vi.fn()}
        />
      </TooltipProvider>,
    );

    expect(folderInput).toHaveValue("C:\\Users\\alice\\Projects");
    expect(fileInput).toHaveValue("C:\\Users\\alice\\brief.md");
  });

  it("disables Browse buttons cleanly when outside Tauri runtime", () => {
    vi.spyOn(backendClient, "isTauriRuntime").mockReturnValue(false);

    render(
      <TooltipProvider>
        <DynamicWorkflowForm
          workflow={SAMPLE_WORKFLOW_PACKAGE}
          suggestedFolders={[]}
          submitting={false}
          platformHint="macos"
          onCancel={vi.fn()}
          onSubmit={vi.fn()}
        />
      </TooltipProvider>,
    );

    expect(
      screen.getByRole("button", { name: "Browse Target Folder" }),
    ).toBeDisabled();
    expect(
      screen.getByRole("button", { name: "Browse Template File" }),
    ).toBeDisabled();
  });
});
