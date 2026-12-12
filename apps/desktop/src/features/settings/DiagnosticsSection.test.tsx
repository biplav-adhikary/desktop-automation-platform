import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DiagnosticsSection } from "./DiagnosticsSection";

const backendClientMock = vi.hoisted(() => ({
  isTauriRuntime: vi.fn(),
  getDiagnosticsStatus: vi.fn(),
  setDiagnosticLogging: vi.fn(),
  openLogsFolder: vi.fn(),
  subscribeDiagnosticsLogging: vi.fn(),
}));

vi.mock("@/api/backendClient", () => backendClientMock);

function renderDiagnostics() {
  const client = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={client}>
      <DiagnosticsSection />
    </QueryClientProvider>,
  );
}

describe("DiagnosticsSection", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    backendClientMock.isTauriRuntime.mockReturnValue(true);
    backendClientMock.subscribeDiagnosticsLogging.mockResolvedValue(() => {});
    backendClientMock.getDiagnosticsStatus.mockResolvedValue({
      diagnosticLoggingEnabled: false,
      logsDirectory: "/Users/test/Library/Logs/DesktopAutomationPlatform",
      orchestratorLogFile:
        "/Users/test/Library/Logs/DesktopAutomationPlatform/orchestrator.log",
      hostLogFile:
        "/Users/test/Library/Logs/DesktopAutomationPlatform/desktop-host.log",
      effectiveLevelSummary: "WARN & ERROR (Default)",
    });
    backendClientMock.setDiagnosticLogging.mockResolvedValue({
      diagnosticLoggingEnabled: true,
      logsDirectory: "/Users/test/Library/Logs/DesktopAutomationPlatform",
      orchestratorLogFile:
        "/Users/test/Library/Logs/DesktopAutomationPlatform/orchestrator.log",
      hostLogFile:
        "/Users/test/Library/Logs/DesktopAutomationPlatform/desktop-host.log",
      effectiveLevelSummary: "INFO & DEBUG (Diagnostic)",
    });
    backendClientMock.openLogsFolder.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.clearAllMocks();
  });

  it("renders default WARN & ERROR baseline and toggles diagnostic logging live", async () => {
    renderDiagnostics();

    expect(
      await screen.findByText(
        "/Users/test/Library/Logs/DesktopAutomationPlatform",
      ),
    ).toBeInTheDocument();
    expect(screen.getByText("WARN & ERROR (Default)")).toBeInTheDocument();

    const toggle = screen.getByRole("switch", {
      name: /Collect Diagnostic Logs/i,
    });
    expect(toggle).toHaveAttribute("aria-checked", "false");

    fireEvent.click(toggle);

    await waitFor(() => {
      expect(backendClientMock.setDiagnosticLogging).toHaveBeenCalledWith(true);
    });
    expect(
      await screen.findByText("INFO & DEBUG (Diagnostic)"),
    ).toBeInTheDocument();
  });

  it("opens the local logs folder when requested", async () => {
    renderDiagnostics();

    await screen.findByText("WARN & ERROR (Default)");
    fireEvent.click(screen.getByRole("button", { name: /Open Logs Folder/i }));

    await waitFor(() => {
      expect(backendClientMock.openLogsFolder).toHaveBeenCalledTimes(1);
    });
  });
});
