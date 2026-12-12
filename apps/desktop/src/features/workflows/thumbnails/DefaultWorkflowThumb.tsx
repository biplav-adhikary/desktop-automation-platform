import {
  AppWindow,
  FolderTree,
  Globe,
  Search,
  Sparkles,
  Workflow,
} from "lucide-react";
import { cn } from "@/lib/cn";
import { formatCapabilityStepLabel, isAiExecutionMode } from "@/lib/format";
import { getCategoryIcon } from "../categoryIcons";
import type { WorkflowThumbnailProps } from "./thumbnailRegistry";

function pickCenterpieceIcon(category: string, capabilities: string[]) {
  const slug = category.trim().toLowerCase();
  if (
    slug === "cleanup" ||
    slug === "documents" ||
    slug === "insights" ||
    slug === "finance" ||
    slug === "routines" ||
    slug === "work" ||
    slug === "research" ||
    slug === "health"
  ) {
    return getCategoryIcon(slug);
  }
  const joined = `${category} ${capabilities.join(" ")}`.toLowerCase();
  if (joined.includes("search") || joined.includes("discovery")) return Search;
  if (joined.includes("browser") || joined.includes("research")) return Globe;
  if (joined.includes("native.ui") || joined.includes("cross-app")) {
    return AppWindow;
  }
  if (joined.includes("file") || joined.includes("native.fs")) {
    return FolderTree;
  }
  if (joined.includes("ai") || joined.includes("llm")) return Sparkles;
  return Workflow;
}

/**
 * Automatic schema-driven thumbnail generator for any workflow.json package
 * that does not register custom artwork. Keeps the UI workflow-independent.
 */
export function DefaultWorkflowThumb({
  workflow,
  isHovered,
}: WorkflowThumbnailProps) {
  const Icon = pickCenterpieceIcon(
    workflow.category,
    workflow.requiredCapabilities,
  );

  const isAi = isAiExecutionMode(workflow.executionMode);

  const glowColor = isAi
    ? "var(--thumb-glow-violet)"
    : "var(--thumb-glow-emerald)";

  const iconTintClass = isAi
    ? "bg-[var(--status-violet-soft)] text-[var(--status-violet)] border-[var(--status-violet-border)]"
    : "bg-[var(--status-success-soft)] text-[var(--status-success)] border-[var(--status-success-border)]";

  const pipelineSteps = Array.from(
    new Set(workflow.requiredCapabilities.map(formatCapabilityStepLabel)),
  ).slice(0, 3);
  if (pipelineSteps.length === 0) {
    pipelineSteps.push("Configure", "Run", "Verify");
  }

  return (
    <div
      className={cn(
        "relative flex h-full w-full flex-col justify-between overflow-hidden bg-[var(--bg-canvas)] p-4 pt-9",
        !isAi && "dot-grid",
      )}
    >
      <div
        aria-hidden="true"
        className="pointer-events-none absolute -top-10 left-1/2 h-40 w-56 -translate-x-1/2 rounded-full blur-2xl"
        style={{
          backgroundColor: glowColor,
          opacity: "var(--thumb-glow-opacity)",
        }}
      />

      <div className="relative z-10 my-auto flex items-center justify-center">
        <div
          className={cn(
            "flex h-14 w-14 items-center justify-center rounded-2xl border shadow-[var(--shadow-control)] transition-transform duration-300",
            iconTintClass,
            isHovered && "scale-105",
          )}
        >
          <Icon className="h-6 w-6" strokeWidth={1.6} />
        </div>
      </div>

      <div className="relative z-10 flex items-center justify-center gap-1.5 font-mono text-[11px]">
        {pipelineSteps.map((step, index) => (
          <div key={step} className="flex items-center gap-1.5">
            {index > 0 && <span className="text-[var(--text-muted)]">→</span>}
            <span className="rounded-md border border-[var(--border-default)] bg-[var(--bg-surface)] px-2 py-0.5 text-[var(--text-secondary)] shadow-[var(--shadow-control)]">
              {step}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
}
