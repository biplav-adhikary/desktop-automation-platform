import { useEffect, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { FileText, FolderOpen } from "lucide-react";
import {
  isTauriRuntime,
  subscribeDiagnosticsLogging,
} from "@/api/backendClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Switch } from "@/components/ui/switch";
import {
  useDiagnosticsStatusQuery,
  useOpenLogsFolderMutation,
  useSetDiagnosticLoggingMutation,
} from "@/hooks/queries/useSystemQueries";
import { getPlatformInfo } from "@/lib/platform";
import { queryKeys } from "@/lib/queryClient";

export interface DiagnosticsSectionProps {
  platformHint?: string | null;
}

export function DiagnosticsSection({ platformHint }: DiagnosticsSectionProps) {
  const tauriAvailable = isTauriRuntime();
  const platform = getPlatformInfo(platformHint);
  const queryClient = useQueryClient();
  const [actionError, setActionError] = useState<string | null>(null);

  const diagnosticsQuery = useDiagnosticsStatusQuery(tauriAvailable);
  const toggleMutation = useSetDiagnosticLoggingMutation();
  const openLogsMutation = useOpenLogsFolderMutation();

  useEffect(() => {
    if (!tauriAvailable) {
      return;
    }

    let cancelled = false;
    let unlisten: (() => void) | undefined;

    void subscribeDiagnosticsLogging((status) => {
      if (!cancelled) {
        queryClient.setQueryData(queryKeys.diagnostics, status);
      }
    }).then((fn) => {
      if (cancelled) {
        fn();
      } else {
        unlisten = fn;
      }
    });

    return () => {
      cancelled = true;
      unlisten?.();
    };
  }, [queryClient, tauriAvailable]);

  const status = diagnosticsQuery.data;
  const diagnosticEnabled = status?.diagnosticLoggingEnabled ?? false;

  const handleToggle = (nextEnabled: boolean) => {
    setActionError(null);
    toggleMutation.mutate(nextEnabled, {
      onError: (err) => {
        setActionError(err instanceof Error ? err.message : String(err));
      },
    });
  };

  const handleOpenLogs = () => {
    setActionError(null);
    openLogsMutation.mutate(undefined, {
      onError: (err) => {
        setActionError(err instanceof Error ? err.message : String(err));
      },
    });
  };

  return (
    <section
      aria-label="Diagnostics and Logs"
      className="divide-y divide-[var(--border-subtle)] rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] shadow-[var(--shadow-card)]"
    >
      <div className="flex flex-wrap items-center justify-between gap-4 p-5">
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              Diagnostic Logging
            </h2>
            <Badge
              variant={diagnosticEnabled ? "info" : "neutral"}
              className="text-[10px]"
            >
              {status?.effectiveLevelSummary ??
                (diagnosticEnabled
                  ? "INFO & DEBUG (Diagnostic)"
                  : "WARN & ERROR (Default)")}
            </Badge>
          </div>
          <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
            Collects warnings and errors by default. Enable to capture{" "}
            <span className="font-medium text-[var(--text-primary)]">
              Info &amp; Debug
            </span>{" "}
            logs live without restarting
            {platform.isMac ? (
              <>
                {" "}
                (also available in{" "}
                <span className="font-medium text-[var(--text-primary)]">
                  Help → Collect Diagnostic Logs
                </span>
                )
              </>
            ) : (
              <>
                {" "}
                (logs folder is also available via{" "}
                <span className="font-medium text-[var(--text-primary)]">
                  {platform.shortcutKey("K")} → Open Logs Folder
                </span>
                )
              </>
            )}
            . API keys and secrets are never logged.
          </p>
        </div>

        <Switch
          aria-label="Collect Diagnostic Logs (Info and Debug)"
          checked={diagnosticEnabled}
          disabled={!tauriAvailable || toggleMutation.isPending}
          onCheckedChange={handleToggle}
        />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-4 p-5">
        <div className="min-w-0 flex-1">
          <div className="flex items-center gap-1.5 text-xs font-medium text-[var(--text-primary)]">
            <FileText className="h-3.5 w-3.5 text-[var(--text-secondary)]" />
            <span>Local Log Files</span>
          </div>
          <p
            className="mt-0.5 truncate font-mono text-[11px] text-[var(--text-secondary)]"
            title={status?.logsDirectory ?? "Unavailable outside desktop app"}
          >
            {status?.logsDirectory ??
              (tauriAvailable
                ? "Resolving logs directory…"
                : "Available in the desktop app")}
          </p>
          {actionError && (
            <p className="mt-1.5 text-xs text-[var(--status-error)]">
              {actionError}
            </p>
          )}
        </div>

        <Button
          variant="secondary"
          size="sm"
          disabled={!tauriAvailable || openLogsMutation.isPending}
          onClick={handleOpenLogs}
        >
          <FolderOpen className="h-3.5 w-3.5" />
          Open Logs Folder
        </Button>
      </div>
    </section>
  );
}
