import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import App from "./App";

const mockInvoke = vi.fn();
const mockListen = vi.fn();

vi.mock("@tauri-apps/api/core", () => ({
  invoke: (...args: unknown[]) => mockInvoke(...args),
}));

vi.mock("@tauri-apps/api/event", () => ({
  listen: (...args: unknown[]) => mockListen(...args),
}));

describe("App", () => {
  beforeEach(() => {
    mockInvoke.mockReset();
    mockListen.mockReset();
    delete (window as unknown as Record<string, unknown>).__TAURI_INTERNALS__;
  });

  it("renders browser preview message when Tauri runtime is absent", () => {
    render(<App />);
    expect(screen.getByText("Desktop Automation Platform")).toBeInTheDocument();
    expect(screen.getByText("Browser Preview")).toBeInTheDocument();
  });

  it("queries backend status and execution engine readiness in Tauri runtime", async () => {
    (window as unknown as Record<string, unknown>).__TAURI_INTERNALS__ = {};
    mockListen.mockResolvedValue(() => {});
    mockInvoke.mockImplementation(async (command: string) => {
      if (command === "get_backend_status") {
        return {
          state: "Healthy",
          port: 51234,
          managedProcess: true,
          lastCheckedAt: "2026-12-06T11:00:00Z",
          health: {
            status: "UP",
            service: "desktop-automation-orchestrator",
            version: "0.1.0",
            timestamp: "2026-12-06T11:00:00Z",
          },
          error: null,
        };
      }
      if (command === "get_engine_status") {
        return {
          nativeConnected: true,
          permissions: {
            platform: "macos",
            accessibilityGranted: true,
            screenRecordingGranted: false,
          },
          controlLock: {
            locked: false,
            executionId: null,
            reason: null,
            interrupted: false,
            expiresInMs: null,
          },
          capabilities: [
            {
              id: "native.ax.inspect@1",
              strategy: "ACCESSIBILITY",
              requiresControlLock: false,
              effectClass: "READ",
              description: "Inspect AX tree",
            },
          ],
        };
      }
      return null;
    });

    render(<App />);

    expect(await screen.findByText("Connected")).toBeInTheDocument();
    expect(screen.getByText("127.0.0.1:51234")).toBeInTheDocument();
    expect(await screen.findByText("Native Ready")).toBeInTheDocument();
    expect(screen.getByText("Granted")).toBeInTheDocument();
    expect(screen.getByText("Not Granted")).toBeInTheDocument();
  });
});
