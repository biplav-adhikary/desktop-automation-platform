import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import * as backendClient from "@/api/backendClient";
import { SystemReadinessView } from "./SystemReadinessView";

describe("SystemReadinessView", () => {
  it("opens macOS Accessibility and Screen Recording Settings via Tauri IPC command", async () => {
    const openSpy = vi
      .spyOn(backendClient, "openPermissionSettings")
      .mockResolvedValue(undefined);

    render(
      <SystemReadinessView
        backendStatus={{
          state: "Healthy",
          port: 49200,
          managedProcess: true,
          lastCheckedAt: "2026-12-12T21:00:00Z",
          health: {
            status: "UP",
            service: "orchestrator",
            version: "0.1.0",
            timestamp: "2026-12-12T21:00:00Z",
          },
          error: null,
        }}
        engineStatus={{
          nativeConnected: true,
          permissions: {
            platform: "macos",
            accessibilityGranted: false,
            screenRecordingGranted: false,
            accessibilitySettingsUri:
              "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility",
            screenRecordingSettingsUri:
              "x-apple.systempreferences:com.apple.preference.security?Privacy_ScreenCapture",
          },
          controlLock: {
            locked: false,
            executionId: null,
            reason: null,
            interrupted: false,
            expiresInMs: null,
          },
          capabilities: [],
        }}
        tauriAvailable={true}
        actionPending={false}
        backendError={null}
        engineError={null}
        onCheckHealth={vi.fn()}
        onRestartBackend={vi.fn()}
        onRefreshEngine={vi.fn()}
      />,
    );

    fireEvent.click(
      screen.getByRole("button", { name: /Open Accessibility Settings/i }),
    );
    await waitFor(() => {
      expect(openSpy).toHaveBeenCalledWith("accessibility");
    });

    fireEvent.click(
      screen.getByRole("button", { name: /Open Screen Recording Settings/i }),
    );
    await waitFor(() => {
      expect(openSpy).toHaveBeenCalledWith("screen_recording");
    });
  });

  it("renders Windows UI Automation readiness and opens Windows Settings deep links", async () => {
    const openSpy = vi
      .spyOn(backendClient, "openPermissionSettings")
      .mockResolvedValue(undefined);

    render(
      <SystemReadinessView
        backendStatus={{
          state: "Healthy",
          port: 49201,
          managedProcess: true,
          lastCheckedAt: "2026-12-20T16:00:00Z",
          health: {
            status: "UP",
            service: "orchestrator",
            version: "0.1.0",
            timestamp: "2026-12-20T16:00:00Z",
          },
          error: null,
        }}
        engineStatus={{
          nativeConnected: true,
          permissions: {
            platform: "windows",
            accessibilityGranted: true,
            screenRecordingGranted: true,
            accessibilitySettingsUri: "ms-settings:easeofaccess",
            screenRecordingSettingsUri: "ms-settings:privacy-graphics",
          },
          controlLock: {
            locked: false,
            executionId: null,
            reason: null,
            interrupted: false,
            expiresInMs: null,
          },
          capabilities: [],
        }}
        tauriAvailable={true}
        actionPending={false}
        backendError={null}
        engineError={null}
        onCheckHealth={vi.fn()}
        onRestartBackend={vi.fn()}
        onRefreshEngine={vi.fn()}
      />,
    );

    expect(
      screen.getByText("Windows Native Execution Layer"),
    ).toBeInTheDocument();
    expect(screen.getByText("Windows UI Automation")).toBeInTheDocument();

    fireEvent.click(
      screen.getByRole("button", { name: /Open Accessibility Settings/i }),
    );
    await waitFor(() => {
      expect(openSpy).toHaveBeenCalledWith("accessibility");
    });

    fireEvent.click(
      screen.getByRole("button", { name: /Open Screen Capture Settings/i }),
    );
    await waitFor(() => {
      expect(openSpy).toHaveBeenCalledWith("screen_recording");
    });
  });
});
