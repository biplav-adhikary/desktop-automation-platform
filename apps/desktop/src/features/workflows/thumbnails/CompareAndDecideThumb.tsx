import { Check, Scale, ShieldCheck } from "lucide-react";
import { cn } from "@/lib/cn";
import type { WorkflowThumbnailProps } from "./thumbnailRegistry";

export function CompareAndDecideThumb({ isHovered }: WorkflowThumbnailProps) {
  return (
    <div className="dot-grid relative flex h-full w-full items-center justify-center gap-3 overflow-hidden bg-[var(--bg-canvas)] p-4 pt-9">
      <div
        aria-hidden="true"
        className="pointer-events-none absolute -right-10 -top-10 h-36 w-36 rounded-full blur-2xl"
        style={{
          backgroundColor: "var(--thumb-glow-violet)",
          opacity: "var(--thumb-glow-opacity)",
        }}
      />

      {/* Left option card */}
      <div
        className={cn(
          "relative z-10 w-[108px] rounded-xl border bg-[var(--bg-surface)] p-2.5 shadow-[var(--shadow-control)] transition-transform duration-300",
          isHovered
            ? "-translate-y-0.5 border-[var(--border-strong)]"
            : "border-[var(--border-default)]",
        )}
      >
        <div className="flex items-center justify-between text-[10px] font-medium text-[var(--text-secondary)]">
          <span>Option A</span>
          <span className="h-1.5 w-1.5 rounded-full bg-[var(--text-muted)]" />
        </div>
        <div className="mt-2 space-y-1.5">
          <div className="h-1.5 w-14 rounded-full bg-[var(--border-strong)]" />
          <div className="h-1.5 w-10 rounded-full bg-[var(--border-default)]" />
        </div>
        <div className="mt-2.5 flex items-center gap-1 text-[10px] font-mono text-[var(--text-muted)]">
          <span>S1 · Tab</span>
        </div>
      </div>

      {/* Center scale connector */}
      <div
        className={cn(
          "relative z-10 flex h-8 w-8 shrink-0 items-center justify-center rounded-full border bg-[var(--bg-surface)] shadow-[var(--shadow-control)] transition-all duration-300",
          isHovered
            ? "scale-105 border-[var(--status-violet-border)] text-[var(--status-violet)]"
            : "border-[var(--border-default)] text-[var(--text-secondary)]",
        )}
      >
        <Scale className="h-4 w-4" />
      </div>

      {/* Winning / recommended option card */}
      <div
        className={cn(
          "relative z-10 w-[114px] rounded-xl border bg-[var(--bg-surface)] p-2.5 shadow-[var(--shadow-control)] transition-all duration-300",
          isHovered
            ? "-translate-y-0.5 border-[var(--status-success-border)]"
            : "border-[var(--status-info-border)]",
        )}
      >
        <div className="flex items-center justify-between text-[10px] font-semibold text-[var(--status-success)]">
          <span>Option B</span>
          <Check className="h-3 w-3" strokeWidth={2.5} />
        </div>
        <div className="mt-2 space-y-1.5">
          <div className="h-1.5 w-16 rounded-full bg-[var(--status-success)] opacity-75" />
          <div className="h-1.5 w-12 rounded-full bg-[var(--border-strong)]" />
        </div>
        <div className="mt-2.5 flex items-center gap-1 text-[10px] text-[var(--status-violet)]">
          <ShieldCheck className="h-3 w-3 shrink-0" />
          <span className="truncate font-medium">Privacy Shield</span>
        </div>
      </div>
    </div>
  );
}
