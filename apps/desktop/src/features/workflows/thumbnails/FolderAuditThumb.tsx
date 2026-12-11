import { Check } from "lucide-react";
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

      {/* Radar scan lens */}
      <div className="relative z-10 mx-auto flex h-24 w-24 shrink-0 items-center justify-center rounded-full border border-[var(--status-info-border)] bg-[var(--status-info-soft)]">
        <div className="h-14 w-14 rounded-full border border-dashed border-[var(--status-info-border)]" />
        <div
          className={cn(
            "absolute inset-0 rounded-full transition-transform duration-500",
            isHovered && "rotate-[24deg]",
          )}
          style={{
            background:
              "conic-gradient(from 0deg, var(--radar-sweep) 0deg, transparent 70deg)",
          }}
        />
        <div className="z-10 h-3 w-3 rounded-full bg-[var(--status-info)]" />
      </div>

      {/* Verified checklist */}
      <div className="relative z-10 flex-1 space-y-2">
        {[
          "Entries indexed",
          "Read-only scope verified",
          "Audit summary ready",
        ].map((line) => (
          <div
            key={line}
            className={cn(
              "flex items-center gap-2 rounded-lg border bg-[var(--bg-surface)] px-2.5 py-1.5 text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-colors duration-300",
              isHovered
                ? "border-[var(--status-info-border)]"
                : "border-[var(--border-default)]",
            )}
          >
            <Check
              className="h-3 w-3 shrink-0 text-[var(--status-success)]"
              strokeWidth={2.25}
            />
            <span className="truncate">{line}</span>
          </div>
        ))}
      </div>
    </div>
  );
}
