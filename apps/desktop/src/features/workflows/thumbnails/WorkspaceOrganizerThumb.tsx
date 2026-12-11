import { ArrowRight } from "lucide-react";
import { cn } from "@/lib/cn";
import type { WorkflowThumbnailProps } from "./thumbnailRegistry";

export function WorkspaceOrganizerThumb({ isHovered }: WorkflowThumbnailProps) {
  return (
    <div className="dot-grid relative flex h-full w-full items-center justify-between gap-2 overflow-hidden bg-[var(--bg-canvas)] p-4 pt-9">
      <div
        aria-hidden="true"
        className="pointer-events-none absolute -left-10 -top-12 h-40 w-40 rounded-full blur-2xl"
        style={{
          backgroundColor: "var(--thumb-glow-emerald)",
          opacity: "var(--thumb-glow-opacity)",
        }}
      />
      <div
        aria-hidden="true"
        className="pointer-events-none absolute -bottom-12 -right-10 h-40 w-40 rounded-full blur-2xl"
        style={{
          backgroundColor: "var(--thumb-glow-indigo)",
          opacity: "var(--thumb-glow-opacity)",
        }}
      />

      {/* Unsorted files */}
      <div className="relative z-10 w-[44%] space-y-2">
        <div
          className={cn(
            "flex items-center justify-between rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 py-1.5 font-mono text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-transform duration-300",
            isHovered && "translate-x-1",
          )}
        >
          <span className="truncate">Invoice_Q3.pdf</span>
          <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--accent-primary)]" />
        </div>
        <div
          className={cn(
            "flex items-center justify-between rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 py-1.5 font-mono text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-transform duration-300 delay-75",
            isHovered && "translate-x-1",
          )}
        >
          <span className="truncate">IMG_4021.png</span>
          <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--status-info)]" />
        </div>
        <div
          className={cn(
            "flex items-center justify-between rounded-lg border border-[var(--status-warning-border)] bg-[var(--bg-surface)] px-2.5 py-1.5 font-mono text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-transform duration-300 delay-100",
            isHovered && "translate-x-1",
          )}
        >
          <span className="truncate">Deck_copy.pdf</span>
          <span className="rounded border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] px-1 text-[10px] font-semibold text-[var(--status-warning)]">
            DUP
          </span>
        </div>
      </div>

      {/* Connector */}
      <div className="relative z-10 shrink-0 text-[var(--accent-primary-hover)]">
        <ArrowRight className="h-5 w-5" strokeWidth={1.75} />
      </div>

      {/* Structured folders */}
      <div className="relative z-10 w-[44%] space-y-2">
        {[
          { label: "/Finance", count: "12", warn: false },
          { label: "/Screenshots", count: "17", warn: false },
          { label: "/_Duplicates", count: "5", warn: true },
        ].map((folder) => (
          <div
            key={folder.label}
            className={cn(
              "flex items-center justify-between rounded-lg border bg-[var(--bg-surface)] px-2.5 py-1.5 text-[11px] shadow-[var(--shadow-control)] transition-colors duration-300",
              isHovered
                ? "border-[var(--status-success-border)]"
                : "border-[var(--border-default)]",
            )}
          >
            <span className="truncate font-medium text-[var(--text-primary)]">
              {folder.label}
            </span>
            <span
              className={cn(
                "tabular-nums text-[11px]",
                folder.warn
                  ? "font-medium text-[var(--status-warning)]"
                  : "text-[var(--text-muted)]",
              )}
            >
              {folder.count}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
}
