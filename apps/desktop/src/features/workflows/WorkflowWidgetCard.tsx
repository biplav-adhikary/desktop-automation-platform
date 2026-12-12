import {
  ArrowRight,
  Cloud,
  Cpu,
  Globe,
  HardDrive,
  Layers,
  RotateCcw,
  Sparkles,
} from "lucide-react";
import { useState } from "react";
import type { WorkflowSummary } from "@/api/workflowClient";
import { SpotlightCard } from "@/components/effects/SpotlightCard";
import { Badge } from "@/components/ui/badge";
import { cn } from "@/lib/cn";
import {
  formatCategory,
  formatConnectivity,
  formatExecutionMode,
  formatReversibility,
} from "@/lib/format";
import { WorkflowThumbnail } from "./thumbnails/thumbnailRegistry";

export interface WorkflowWidgetCardProps {
  workflow: WorkflowSummary;
  onSelect: (workflowId: string) => void;
}

export function WorkflowWidgetCard({
  workflow,
  onSelect,
}: WorkflowWidgetCardProps) {
  const [hovered, setHovered] = useState(false);

  const modeVariant =
    workflow.executionMode === "DETERMINISTIC"
      ? "success"
      : workflow.executionMode === "AI_POWERED"
        ? "violet"
        : "accent";

  const ModeIcon =
    workflow.executionMode === "DETERMINISTIC"
      ? Cpu
      : workflow.executionMode === "AI_POWERED"
        ? Sparkles
        : Layers;

  const ConnectivityIcon =
    workflow.connectivity === "OFFLINE_CAPABLE"
      ? HardDrive
      : workflow.connectivity === "ONLINE_REQUIRED"
        ? Globe
        : Cloud;

  return (
    <SpotlightCard
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      className="group flex min-h-[320px] flex-col"
    >
      <button
        type="button"
        onClick={() => onSelect(workflow.id)}
        className="flex flex-1 flex-col justify-between text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--accent-primary)] rounded-2xl cursor-pointer"
      >
        {/* Huge Visual Thumbnail Stage (~58% of widget) */}
        <div className="relative m-2.5 h-48 isolate overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]">
          <div
            className="h-full w-full overflow-hidden rounded-[11px]"
            style={{
              transform: "translateZ(0)",
              clipPath: "inset(0 round 11px)",
            }}
          >
            <WorkflowThumbnail workflow={workflow} isHovered={hovered} />
          </div>

          <Badge
            variant={modeVariant}
            className="absolute left-3 top-3 z-20 shadow-[var(--shadow-control)] backdrop-blur-sm"
          >
            <ModeIcon className="h-3 w-3" />
            {formatExecutionMode(workflow.executionMode)}
          </Badge>

          <Badge
            variant="neutral"
            className="absolute right-3 top-3 z-20 shadow-[var(--shadow-control)] backdrop-blur-sm"
          >
            <ConnectivityIcon className="h-3 w-3" />
            {formatConnectivity(workflow.connectivity)}
          </Badge>
        </div>

        {/* Content & Footer (~42% of widget) */}
        <div className="flex flex-1 flex-col justify-between px-4 pb-4 pt-1.5">
          <div>
            <div className="flex items-center justify-between gap-2">
              <h2 className="text-[16px] font-semibold tracking-[-0.01em] text-[var(--text-primary)]">
                {workflow.name}
              </h2>
              <span className="font-mono text-[11px] text-[var(--text-muted)] opacity-75 transition-opacity group-hover:opacity-100">
                v{workflow.version}
              </span>
            </div>
            <p className="mt-1.5 line-clamp-2 text-[13px] leading-relaxed text-[var(--text-secondary)]">
              {workflow.description}
            </p>
          </div>

          <div className="mt-4 flex items-center justify-between border-t border-[var(--border-subtle)] pt-3 text-xs">
            <div className="flex items-center gap-2 text-[var(--text-muted)]">
              {workflow.reversibility === "REVERSIBLE" && (
                <>
                  <span className="inline-flex items-center gap-1 font-medium text-[var(--status-success)]">
                    <RotateCcw className="h-3 w-3" />
                    {formatReversibility(workflow.reversibility)}
                  </span>
                  <span>·</span>
                </>
              )}
              <span>{formatCategory(workflow.category)}</span>
            </div>

            <span className="inline-flex items-center gap-1 font-medium text-[var(--accent-primary-hover)]">
              Configure
              <ArrowRight
                className={cn(
                  "h-3.5 w-3.5 transition-transform duration-200",
                  hovered && "translate-x-0.5",
                )}
              />
            </span>
          </div>
        </div>
      </button>
    </SpotlightCard>
  );
}
