import { ExternalLink, RefreshCw } from "lucide-react";
import { useState } from "react";
import {
  openPermissionSettings,
  type BackendStatusSnapshot,
  type EngineStatusDto,
  type PermissionSettingsKind,
} from "@/api/backendClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { getPlatformInfo, type PlatformInfo } from "@/lib/platform";

export interface ReadinessStepProps {
  backendStatus: BackendStatusSnapshot | null;
  engineStatus: EngineStatusDto | null;
  tauriAvailable: boolean;
  platform?: PlatformInfo;
  onRefreshHealth: () => void;
}

export function ReadinessStep({
  backendStatus,
  engineStatus,
  tauriAvailable,
  platform,
  onRefreshHealth,
}: ReadinessStepProps) {
  const resolvedPlatform =
    platform ?? getPlatformInfo(engineStatus?.permissions.platform);

  const backendState =
    backendStatus?.state ?? (tauriAvailable ? "Starting" : "Healthy");
  const isHealthy = backendState === "Healthy";
  const isStarting = backendState === "Starting";

  const axGranted = Boolean(engineStatus?.permissions.accessibilityGranted);
  const screenGranted = Boolean(
    engineStatus?.permissions.screenRecordingGranted,
  );
  const [openingPane, setOpeningPane] = useState<PermissionSettingsKind | null>(
    null,
  );

  const handleOpenSettings = async (permission: PermissionSettingsKind) => {
    if (!tauriAvailable) return;
    setOpeningPane(permission);
    try {
      await openPermissionSettings(permission);
    } catch {
      // Non-blocking during onboarding; System -> Permissions surfaces full error details.
    } finally {
      setOpeningPane(null);
    }
  };

  return (
    <div className="space-y-5">
      <Badge variant="info" className="px-3 py-1">
        Quick system check · Non-blocking
      </Badge>

      <h2 className="text-2xl font-semibold leading-tight tracking-[-0.02em] text-[var(--text-primary)] sm:text-3xl">
        Your {resolvedPlatform.deviceLabel} is ready to go.
      </h2>

      <p className="text-[13.5px] leading-relaxed text-[var(--text-secondary)]">
        Local and headless workflows work immediately with zero extra setup.{" "}
        {resolvedPlatform.isMac
          ? "Optional macOS desktop permissions can be granted later whenever you run cross-app UI workflows."
          : `Optional ${resolvedPlatform.osName} UI automation capabilities can be enabled later whenever you run cross-app workflows.`}
      </p>

      <div className="space-y-2.5">
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-4 py-3">
          <div className="flex items-center gap-3">
            <span
              className="h-2.5 w-2.5 shrink-0 rounded-full"
              style={{
                backgroundColor: isHealthy
                  ? "var(--status-success)"
                  : isStarting
                    ? "var(--status-warning)"
                    : "var(--status-danger)",
              }}
            />
            <div>
              <div className="text-xs font-medium text-[var(--text-primary)]">
                Local Orchestrator Engine
              </div>
              <div className="text-xs text-[var(--text-muted)]">
                {tauriAvailable
                  ? backendStatus?.port
                    ? `Bound to 127.0.0.1:${backendStatus.port} · Local SQLite active`
                    : "Starting managed local orchestrator…"
                  : "Browser preview mode (run inside Tauri for live engine)"}
              </div>
            </div>
          </div>
          <div className="flex items-center gap-2">
            {!isHealthy && tauriAvailable && (
              <Button size="sm" variant="secondary" onClick={onRefreshHealth}>
                <RefreshCw className="h-3 w-3" />
                Retry
              </Button>
            )}
            <Badge
              variant={
                isHealthy ? "success" : isStarting ? "warning" : "danger"
              }
            >
              {tauriAvailable ? backendState : "Preview"}
            </Badge>
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-4 py-3">
          <div className="flex items-center gap-3">
            <span
              className="h-2.5 w-2.5 shrink-0 rounded-full"
              style={{ backgroundColor: "var(--status-success)" }}
            />
            <div>
              <div className="text-xs font-medium text-[var(--text-primary)]">
                Built-In Local Workflows
              </div>
              <div className="text-xs text-[var(--text-muted)]">
                Rule-based and AI-powered workflows ready to configure
              </div>
            </div>
          </div>
          <Badge variant="success">Ready now</Badge>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-4 py-3">
          <div className="flex items-center gap-3">
            <span
              className="h-2.5 w-2.5 shrink-0 rounded-full"
              style={{
                backgroundColor:
                  axGranted && screenGranted
                    ? "var(--status-success)"
                    : resolvedPlatform.isMac
                      ? "var(--status-warning)"
                      : "var(--status-info)",
              }}
            />
            <div>
              <div className="text-xs font-medium text-[var(--text-primary)]">
                {resolvedPlatform.isMac
                  ? "macOS UI Automation"
                  : `${resolvedPlatform.osName} UI Automation`}{" "}
                <span className="font-normal text-[var(--text-muted)]">
                  (Optional — for cross-app UI workflows)
                </span>
              </div>
              <div className="text-xs text-[var(--text-muted)]">
                {resolvedPlatform.isMac
                  ? `Accessibility: ${axGranted ? "Granted" : "Not granted"} · Screen Recording: ${screenGranted ? "Granted" : "Not granted"}`
                  : `Managed via ${resolvedPlatform.systemSettingsName} when desktop UI workflows run`}
              </div>
            </div>
          </div>
          <div className="flex items-center gap-1.5">
            {resolvedPlatform.isMac ? (
              <>
                {!axGranted && tauriAvailable && (
                  <Button
                    type="button"
                    size="sm"
                    variant="secondary"
                    disabled={openingPane === "accessibility"}
                    onClick={() => void handleOpenSettings("accessibility")}
                  >
                    Accessibility
                    <ExternalLink className="h-3 w-3" />
                  </Button>
                )}
                {!screenGranted && tauriAvailable && (
                  <Button
                    type="button"
                    size="sm"
                    variant="secondary"
                    disabled={openingPane === "screen_recording"}
                    onClick={() => void handleOpenSettings("screen_recording")}
                  >
                    Screen Recording
                    <ExternalLink className="h-3 w-3" />
                  </Button>
                )}
                {axGranted && screenGranted && (
                  <Badge variant="success">All granted</Badge>
                )}
              </>
            ) : (
              <Badge
                variant={axGranted && screenGranted ? "success" : "neutral"}
              >
                {axGranted && screenGranted ? "Ready" : "Optional"}
              </Badge>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
