import { FolderLock, ListChecks, RotateCcw } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { getPlatformInfo, type PlatformInfo } from "@/lib/platform";

export interface TrustSafetyStepProps {
  platform?: PlatformInfo;
}

export function TrustSafetyStep({ platform }: TrustSafetyStepProps) {
  const resolvedPlatform = platform ?? getPlatformInfo();

  return (
    <div className="space-y-5">
      <Badge variant="success" className="px-3 py-1">
        Local-first safety architecture
      </Badge>

      <h2 className="text-2xl font-semibold leading-tight tracking-[-0.02em] text-[var(--text-primary)] sm:text-3xl">
        Built for trust. Transparent and reversible.
      </h2>

      <p className="text-[13.5px] leading-relaxed text-[var(--text-secondary)]">
        Your documents, execution logs, and credentials stay on your{" "}
        {resolvedPlatform.deviceLabel}. Every workflow runs inside explicit
        boundaries you control.
      </p>

      <div className="grid grid-cols-1 gap-3.5 pt-1 sm:grid-cols-3">
        <div className="space-y-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-4">
          <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]">
            <FolderLock className="h-[18px] w-[18px]" />
          </div>
          <div className="text-sm font-semibold text-[var(--text-primary)]">
            Scoped Access
          </div>
          <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
            Workflows only reach folders, documents, and apps you explicitly
            approve — outside paths and unauthorized actions are blocked.
          </p>
        </div>

        <div className="space-y-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-4">
          <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-[var(--status-warning-soft)] text-[var(--status-warning)]">
            <ListChecks className="h-[18px] w-[18px]" />
          </div>
          <div className="text-sm font-semibold text-[var(--text-primary)]">
            Preview &amp; Approve
          </div>
          <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
            Review proposed plans, inspect every action, and approve sensitive
            or interactive steps before anything changes.
          </p>
        </div>

        <div className="space-y-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-4">
          <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-[var(--status-success-soft)] text-[var(--status-success)]">
            <RotateCcw className="h-[18px] w-[18px]" />
          </div>
          <div className="text-sm font-semibold text-[var(--text-primary)]">
            Reversible by Design
          </div>
          <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
            Supported workflows record a local rollback journal so you can undo
            changes and restore prior state in one click.
          </p>
        </div>
      </div>
    </div>
  );
}
