import { OctagonAlert } from "lucide-react";
import type { ControlLockStatusDto } from "@/api/backendClient";
import { Button } from "@/components/ui/button";

export interface ControlLockBannerProps {
  controlLock: ControlLockStatusDto | null | undefined;
  onInterrupt: () => void;
  disabled?: boolean;
}

export function ControlLockBanner({
  controlLock,
  onInterrupt,
  disabled = false,
}: ControlLockBannerProps) {
  if (!controlLock?.locked) return null;

  return (
    <div
      role="alert"
      className="flex flex-wrap items-center justify-between gap-3 border-b border-[color-mix(in_srgb,var(--status-danger)_35%,transparent)] bg-[var(--status-danger-soft)] px-5 py-2.5 text-xs text-[var(--text-primary)]"
    >
      <div className="flex items-center gap-2">
        <OctagonAlert className="h-4 w-4 shrink-0 text-[var(--status-danger)]" />
        <span>
          <strong>Exclusive Desktop Control Active</strong>
          {controlLock.executionId ? (
            <>
              {" "}
              — Execution{" "}
              <code className="rounded bg-[var(--bg-canvas)] px-1.5 py-0.5 font-mono text-[11px]">
                {controlLock.executionId}
              </code>
            </>
          ) : null}
          {controlLock.reason ? ` (${controlLock.reason})` : ""}
        </span>
      </div>
      <Button
        variant="danger"
        size="sm"
        disabled={disabled}
        onClick={onInterrupt}
      >
        Release Control
      </Button>
    </div>
  );
}
