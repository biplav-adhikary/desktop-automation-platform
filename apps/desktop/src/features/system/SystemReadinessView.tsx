import {
  AlertCircle,
  Cpu,
  ExternalLink,
  RefreshCw,
  RotateCw,
  ShieldCheck,
} from "lucide-react";
import { useState } from "react";
import {
  openPermissionSettings,
  type BackendStatusSnapshot,
  type EngineStatusDto,
  type PermissionSettingsKind,
} from "@/api/backendClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { getPlatformInfo } from "@/lib/platform";
import { formatCapabilityName } from "@/lib/format";

export interface SystemReadinessViewProps {
  backendStatus: BackendStatusSnapshot | null;
  engineStatus: EngineStatusDto | null;
  tauriAvailable: boolean;
  actionPending: boolean;
  backendError: string | null;
  engineError: string | null;
  onCheckHealth: () => void;
  onRestartBackend: () => void;
  onRefreshEngine: () => void;
}

export function SystemReadinessView({
  backendStatus,
  engineStatus,
  tauriAvailable,
  actionPending,
  backendError,
  engineError,
  onCheckHealth,
  onRestartBackend,
  onRefreshEngine,
}: SystemReadinessViewProps) {
  const platform = getPlatformInfo(engineStatus?.permissions.platform);

  const backendState =
    backendStatus?.state ?? (tauriAvailable ? "Starting" : "Stopped");
  const backendVariant =
    backendState === "Healthy"
      ? "success"
      : backendState === "Starting"
        ? "warning"
        : "danger";

  const axGranted = Boolean(engineStatus?.permissions.accessibilityGranted);
  const screenGranted = Boolean(
    engineStatus?.permissions.screenRecordingGranted,
  );
  const [settingsError, setSettingsError] = useState<string | null>(null);
  const [openingPane, setOpeningPane] = useState<PermissionSettingsKind | null>(
    null,
  );

  const handleOpenSettings = async (permission: PermissionSettingsKind) => {
    if (!tauriAvailable) return;
    setSettingsError(null);
    setOpeningPane(permission);
    try {
      await openPermissionSettings(permission);
    } catch (err) {
      setSettingsError(err instanceof Error ? err.message : String(err));
    } finally {
      setOpeningPane(null);
    }
  };

  return (
    <div className="mx-auto max-w-5xl space-y-6 p-6 sm:p-8">
      <header>
        <h1 className="text-[22px] font-semibold leading-7 tracking-[-0.02em] text-[var(--text-primary)]">
          System &amp; Permissions
        </h1>
        <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
          Local orchestrator health, {platform.osName} desktop permissions, and
          registered native capabilities.
        </p>
      </header>

      {(backendError || engineError || settingsError) && (
        <div
          role="alert"
          className="flex items-center gap-2 rounded-xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--status-danger-soft)] px-4 py-3 text-xs text-[var(--text-primary)]"
        >
          <AlertCircle className="h-4 w-4 shrink-0 text-[var(--status-danger)]" />
          <span>{backendError ?? engineError ?? settingsError}</span>
        </div>
      )}

      <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
        {/* Local Orchestrator Card */}
        <section className="space-y-4 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-inset)]">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Cpu className="h-4 w-4 text-[var(--accent-primary-hover)]" />
              <h2 className="text-sm font-semibold text-[var(--text-primary)]">
                Spring Boot Orchestrator
              </h2>
            </div>
            <Badge variant={backendVariant}>
              {tauriAvailable ? backendState : "Browser Preview"}
            </Badge>
          </div>

          <dl className="space-y-2 text-xs">
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--text-muted)]">Loopback Endpoint</dt>
              <dd className="font-mono text-[var(--text-primary)]">
                {backendStatus?.port
                  ? `127.0.0.1:${backendStatus.port}`
                  : "Not connected"}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--text-muted)]">Service Version</dt>
              <dd className="font-mono text-[var(--text-primary)]">
                {backendStatus?.health?.version ?? "—"}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--text-muted)]">Process Mode</dt>
              <dd className="text-[var(--text-secondary)]">
                {backendStatus?.managedProcess
                  ? "Managed by Tauri"
                  : "External / Standalone"}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--text-muted)]">IPC Security</dt>
              <dd className="font-mono text-[var(--text-secondary)]">
                X-Session-Token (Rust-only)
              </dd>
            </div>
          </dl>

          {backendStatus?.error && (
            <p className="rounded-lg bg-[var(--status-danger-soft)] px-3 py-2 text-xs text-[var(--status-danger)]">
              {backendStatus.error}
            </p>
          )}

          <div className="flex flex-wrap items-center gap-2 border-t border-[var(--border-subtle)] pt-3">
            <Button
              size="sm"
              variant="secondary"
              disabled={!tauriAvailable || actionPending}
              onClick={onCheckHealth}
            >
              <RefreshCw className="h-3.5 w-3.5" />
              Check Health
            </Button>
            <Button
              size="sm"
              variant="secondary"
              disabled={!tauriAvailable || actionPending}
              onClick={onRestartBackend}
            >
              <RotateCw className="h-3.5 w-3.5" />
              Restart Backend
            </Button>
          </div>
        </section>

        {/* Native Execution Layer Card */}
        <section className="space-y-4 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-inset)]">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <ShieldCheck className="h-4 w-4 text-[var(--status-info)]" />
              <h2 className="text-sm font-semibold text-[var(--text-primary)]">
                {platform.osName} Native Execution Layer
              </h2>
            </div>
            <Badge variant={engineStatus?.nativeConnected ? "info" : "neutral"}>
              {engineStatus
                ? `${engineStatus.capabilities.length} Capabilities`
                : "Unavailable"}
            </Badge>
          </div>

          <dl className="space-y-2.5 text-xs">
            {platform.isMac ? (
              <>
                <div className="flex items-center justify-between gap-2">
                  <dt className="text-[var(--text-secondary)]">
                    Accessibility APIs
                  </dt>
                  <dd className="flex items-center gap-2">
                    <Badge variant={axGranted ? "success" : "warning"}>
                      {axGranted ? "Granted" : "Not Granted"}
                    </Badge>
                    {!axGranted && tauriAvailable && (
                      <button
                        type="button"
                        disabled={openingPane === "accessibility"}
                        onClick={() => void handleOpenSettings("accessibility")}
                        aria-label="Open Accessibility Settings"
                        title={`Open ${platform.systemSettingsName} → Accessibility`}
                        className="inline-flex cursor-pointer items-center gap-1 rounded px-1 py-0.5 text-[11px] font-medium text-[var(--accent-primary-hover)] hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] disabled:opacity-50"
                      >
                        Settings
                        <ExternalLink className="h-3 w-3" />
                      </button>
                    )}
                  </dd>
                </div>

                <div className="flex items-center justify-between gap-2">
                  <dt className="text-[var(--text-secondary)]">
                    Screen Recording (Optional)
                  </dt>
                  <dd className="flex items-center gap-2">
                    <Badge variant={screenGranted ? "success" : "warning"}>
                      {screenGranted ? "Granted" : "Not Granted"}
                    </Badge>
                    {!screenGranted && tauriAvailable && (
                      <button
                        type="button"
                        disabled={openingPane === "screen_recording"}
                        onClick={() =>
                          void handleOpenSettings("screen_recording")
                        }
                        aria-label="Open Screen Recording Settings"
                        title={`Open ${platform.systemSettingsName} → Screen Recording`}
                        className="inline-flex cursor-pointer items-center gap-1 rounded px-1 py-0.5 text-[11px] font-medium text-[var(--accent-primary-hover)] hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] disabled:opacity-50"
                      >
                        Settings
                        <ExternalLink className="h-3 w-3" />
                      </button>
                    )}
                  </dd>
                </div>
              </>
            ) : (
              <>
                <div className="flex items-center justify-between gap-2">
                  <dt className="text-[var(--text-secondary)]">
                    {platform.isWindows
                      ? "Windows UI Automation"
                      : "UI Automation (Optional)"}
                  </dt>
                  <dd className="flex items-center gap-2">
                    <Badge variant={axGranted ? "success" : "neutral"}>
                      {axGranted ? "Available" : "Optional"}
                    </Badge>
                    {platform.isWindows &&
                      tauriAvailable &&
                      engineStatus?.permissions.accessibilitySettingsUri && (
                        <button
                          type="button"
                          disabled={openingPane === "accessibility"}
                          onClick={() =>
                            void handleOpenSettings("accessibility")
                          }
                          aria-label="Open Accessibility Settings"
                          title={`Open ${platform.systemSettingsName} → Accessibility`}
                          className="inline-flex cursor-pointer items-center gap-1 rounded px-1 py-0.5 text-[11px] font-medium text-[var(--accent-primary-hover)] hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] disabled:opacity-50"
                        >
                          Settings
                          <ExternalLink className="h-3 w-3" />
                        </button>
                      )}
                  </dd>
                </div>

                <div className="flex items-center justify-between gap-2">
                  <dt className="text-[var(--text-secondary)]">
                    {platform.isWindows
                      ? "Screen Capture"
                      : "Screen Capture (Optional)"}
                  </dt>
                  <dd className="flex items-center gap-2">
                    <Badge variant={screenGranted ? "success" : "neutral"}>
                      {screenGranted ? "Available" : "Optional"}
                    </Badge>
                    {platform.isWindows &&
                      tauriAvailable &&
                      engineStatus?.permissions.screenRecordingSettingsUri && (
                        <button
                          type="button"
                          disabled={openingPane === "screen_recording"}
                          onClick={() =>
                            void handleOpenSettings("screen_recording")
                          }
                          aria-label="Open Screen Capture Settings"
                          title={`Open ${platform.systemSettingsName} → Graphics Capture`}
                          className="inline-flex cursor-pointer items-center gap-1 rounded px-1 py-0.5 text-[11px] font-medium text-[var(--accent-primary-hover)] hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] disabled:opacity-50"
                        >
                          Settings
                          <ExternalLink className="h-3 w-3" />
                        </button>
                      )}
                  </dd>
                </div>
              </>
            )}

            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--text-secondary)]">
                Exclusive Control Lock
              </dt>
              <dd>
                <Badge
                  variant={
                    engineStatus?.controlLock.locked ? "danger" : "neutral"
                  }
                >
                  {engineStatus?.controlLock.locked ? "Active" : "Idle"}
                </Badge>
              </dd>
            </div>
          </dl>

          <div className="flex items-center gap-2 border-t border-[var(--border-subtle)] pt-3">
            <Button
              size="sm"
              variant="secondary"
              disabled={!tauriAvailable}
              onClick={onRefreshEngine}
            >
              <RefreshCw className="h-3.5 w-3.5" />
              Refresh Capabilities
            </Button>
          </div>
        </section>
      </div>

      {/* Capability Registry List */}
      {engineStatus && engineStatus.capabilities.length > 0 && (
        <section className="space-y-3 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-inset)]">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              Registered Native Capabilities
            </h2>
            <span className="tabular-nums text-xs text-[var(--text-muted)]">
              {engineStatus.capabilities.length} available
            </span>
          </div>

          <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
            {engineStatus.capabilities.map((cap) => (
              <div
                key={cap.id}
                className="flex items-start justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3 py-2.5 text-xs"
              >
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="font-semibold text-[var(--text-primary)]">
                      {formatCapabilityName(cap.id)}
                    </span>
                    <span className="truncate font-mono text-[10px] text-[var(--text-muted)]">
                      {cap.id}
                    </span>
                  </div>
                  <div className="mt-0.5 text-[11px] text-[var(--text-muted)]">
                    {cap.description}
                  </div>
                </div>
                <Badge variant="neutral" className="shrink-0">
                  {cap.strategy}
                </Badge>
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}
