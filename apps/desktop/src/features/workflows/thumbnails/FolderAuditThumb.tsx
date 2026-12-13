import { Check, ShieldAlert, Sparkles } from "lucide-react";
import { cn } from "@/lib/cn";
import type { WorkflowThumbnailProps } from "./thumbnailRegistry";

export function FolderAuditThumb({ isHovered }: WorkflowThumbnailProps) {
  return (
    <div className="dot-grid relative flex h-full w-full items-center justify-between gap-4 overflow-hidden bg-[var(--bg-canvas)] p-4 pt-9">
      <div
        aria-hidden="true"
        className="pointer-events-none absolute -right-10 -top-12 h-40 w-40 rounded-full blur-2xl"
        style={{
          backgroundColor: "var(--thumb-glow-sky)",
          opacity: "var(--thumb-glow-opacity)",
        }}
      />

      {/* Health Score Ring Preview */}
      <div className="relative z-10 mx-auto flex h-24 w-24 shrink-0 items-center justify-center rounded-full border border-[var(--status-info-border)] bg-[var(--bg-surface)] shadow-[var(--shadow-control)]">
        <svg className="h-20 w-20 -rotate-90" viewBox="0 0 80 80">
          <circle
            cx="40"
            cy="40"
            r="32"
            fill="none"
            stroke="var(--border-default)"
            strokeWidth="6"
          />
          <circle
            cx="40"
            cy="40"
            r="32"
            fill="none"
            stroke="var(--status-success)"
            strokeWidth="6"
            strokeLinecap="round"
            strokeDasharray="201"
            strokeDashoffset={isHovered ? "28" : "44"}
            className="transition-all duration-500"
          />
        </svg>
        <div className="absolute inset-0 flex flex-col items-center justify-center">
          <span className="text-lg font-bold leading-none tabular-nums text-[var(--status-success)]">
            84
          </span>
          <span className="mt-0.5 text-[9px] font-medium uppercase tracking-wider text-[var(--text-muted)]">
            Health
          </span>
        </div>
      </div>

      {/* Insight highlights */}
      <div className="relative z-10 flex-1 space-y-1.5">
        <div
          className={cn(
            "flex items-center gap-2 rounded-lg border bg-[var(--bg-surface)] px-2.5 py-1.5 text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-colors duration-300",
            isHovered
              ? "border-[var(--status-success-border)]"
              : "border-[var(--border-default)]",
          )}
        >
          <Check
            className="h-3 w-3 shrink-0 text-[var(--status-success)]"
            strokeWidth={2.25}
          />
          <span className="truncate">Reclaimable space &amp; dupes</span>
        </div>
        <div
          className={cn(
            "flex items-center gap-2 rounded-lg border bg-[var(--bg-surface)] px-2.5 py-1.5 text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-colors duration-300",
            isHovered
              ? "border-[var(--status-warning-border)]"
              : "border-[var(--border-default)]",
          )}
        >
          <ShieldAlert className="h-3 w-3 shrink-0 text-[var(--status-warning)]" />
          <span className="truncate">Hygiene &amp; privacy alerts</span>
        </div>
        <div
          className={cn(
            "flex items-center gap-2 rounded-lg border bg-[var(--bg-surface)] px-2.5 py-1.5 text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-colors duration-300",
            isHovered
              ? "border-[var(--status-violet-border)]"
              : "border-[var(--border-default)]",
          )}
        >
          <Sparkles className="h-3 w-3 shrink-0 text-[var(--status-violet)]" />
          <span className="truncate">Optional AI brief</span>
        </div>
      </div>
    </div>
  );
}
