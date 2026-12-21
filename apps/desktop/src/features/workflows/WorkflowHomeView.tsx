import { motion } from "motion/react";
import {
  AlertCircle,
  ArrowRight,
  Cpu,
  LayoutGrid,
  RefreshCw,
  Search,
  SlidersHorizontal,
} from "lucide-react";
import { useMemo } from "react";
import type { BackendLifecycleState } from "@/api/backendClient";
import type { ExecutionResponse, WorkflowSummary } from "@/api/workflowClient";
import { ShinyText } from "@/components/effects/ShinyText";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import {
  formatCategory,
  getCategoryOrder,
  isAiExecutionMode,
} from "@/lib/format";
import { getPlatformInfo } from "@/lib/platform";
import { type ModeFilter, useAppStore } from "@/stores/useAppStore";
import { getCategoryIcon } from "./categoryIcons";
import { WorkflowWidgetCard } from "./WorkflowWidgetCard";

export interface WorkflowHomeViewProps {
  workflows: WorkflowSummary[];
  loading: boolean;
  backendState?: BackendLifecycleState | null;
  backendError?: string | null;
  restartingBackend?: boolean;
  error: string | null;
  executions: ExecutionResponse[];
  onRefresh: () => void;
  onRestartBackend?: () => void;
}

export function WorkflowHomeView({
  workflows,
  loading,
  backendState = null,
  backendError = null,
  restartingBackend = false,
  error,
  executions,
  onRefresh,
  onRestartBackend,
}: WorkflowHomeViewProps) {
  const modeFilter = useAppStore((s) => s.modeFilter);
  const categoryFilter = useAppStore((s) => s.categoryFilter);
  const setModeFilter = useAppStore((s) => s.setModeFilter);
  const setCategoryFilter = useAppStore((s) => s.setCategoryFilter);
  const resetFilters = useAppStore((s) => s.resetFilters);
  const openWorkflowConfig = useAppStore((s) => s.openWorkflowConfig);
  const openExecution = useAppStore((s) => s.openExecution);
  const setCommandPaletteOpen = useAppStore((s) => s.setCommandPaletteOpen);
  const platform = getPlatformInfo();

  const pendingApprovalRun = executions.find(
    (exec) => exec.state === "AWAITING_APPROVAL",
  );
  const runningRun = executions.find(
    (exec) => exec.state === "RUNNING" || exec.state === "COMPENSATING",
  );
  const highlightedRun = pendingApprovalRun ?? runningRun;

  const modeCounts = useMemo(() => {
    let deterministic = 0;
    let aiPowered = 0;
    for (const wf of workflows) {
      if (isAiExecutionMode(wf.executionMode)) {
        aiPowered += 1;
      } else {
        deterministic += 1;
      }
    }
    return {
      all: workflows.length,
      deterministic,
      aiPowered,
    };
  }, [workflows]);

  const modeFilteredWorkflows = useMemo(() => {
    return workflows.filter((wf) => {
      if (modeFilter === "ALL") return true;
      if (modeFilter === "DETERMINISTIC") {
        return wf.executionMode === "DETERMINISTIC";
      }
      return isAiExecutionMode(wf.executionMode);
    });
  }, [workflows, modeFilter]);

  // Build ordered domain category chips respecting the active mode filter.
  const categoryBuckets = useMemo(() => {
    const counts = new Map<string, number>();
    for (const wf of modeFilteredWorkflows) {
      const slug = (wf.category || "general").trim().toLowerCase();
      counts.set(slug, (counts.get(slug) ?? 0) + 1);
    }
    return Array.from(counts.entries())
      .sort(([a], [b]) => {
        const orderDiff = getCategoryOrder(a) - getCategoryOrder(b);
        return orderDiff !== 0 ? orderDiff : a.localeCompare(b);
      })
      .map(([slug, count]) => ({
        slug,
        label: formatCategory(slug),
        count,
      }));
  }, [modeFilteredWorkflows]);

  const effectiveCategoryFilter =
    categoryFilter === "ALL" ||
    categoryBuckets.some((b) => b.slug === categoryFilter.trim().toLowerCase())
      ? categoryFilter
      : "ALL";

  const filteredWorkflows = useMemo(() => {
    return modeFilteredWorkflows.filter((wf) => {
      const slug = (wf.category || "general").trim().toLowerCase();
      return (
        effectiveCategoryFilter === "ALL" ||
        slug === effectiveCategoryFilter.toLowerCase()
      );
    });
  }, [modeFilteredWorkflows, effectiveCategoryFilter]);

  const handleSelectMode = (nextMode: ModeFilter) => {
    setModeFilter(nextMode);
    if (categoryFilter !== "ALL") {
      const hasCategoryInMode = workflows.some((wf) => {
        const modeOk =
          nextMode === "ALL"
            ? true
            : nextMode === "DETERMINISTIC"
              ? wf.executionMode === "DETERMINISTIC"
              : isAiExecutionMode(wf.executionMode);
        const slug = (wf.category || "general").trim().toLowerCase();
        return modeOk && slug === categoryFilter.toLowerCase();
      });
      if (!hasCategoryInMode) {
        setCategoryFilter("ALL");
      }
    }
  };

  return (
    <div className="mx-auto max-w-6xl space-y-5 p-6 sm:p-8">
      {/* Header & Filters */}
      <header className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-[22px] font-semibold leading-7 tracking-[-0.02em] text-[var(--text-primary)]">
            Workflows
          </h1>
          <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
            Pick an outcome to automate safely on your {platform.deviceLabel}.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setCommandPaletteOpen(true)}
            className="hidden items-center gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-1.5 text-xs text-[var(--text-muted)] transition-colors hover:border-[var(--border-default)] hover:text-[var(--text-secondary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] md:inline-flex cursor-pointer"
          >
            <Search className="h-3.5 w-3.5" />
            <span>Search workflows…</span>
            <kbd className="rounded border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-1.5 py-0.5 font-mono text-[11px]">
              {platform.shortcutKey("K")}
            </kbd>
          </button>

          <div
            role="group"
            aria-label="Filter workflows by type"
            className="inline-flex items-center gap-0.5 rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)] p-1"
          >
            {(
              [
                { value: "ALL", label: "All", count: modeCounts.all },
                {
                  value: "DETERMINISTIC",
                  label: "Rule-Based",
                  count: modeCounts.deterministic,
                },
                {
                  value: "AI_POWERED",
                  label: "AI-Powered",
                  count: modeCounts.aiPowered,
                },
              ] as const
            ).map((option) => {
              const active = modeFilter === option.value;
              return (
                <button
                  key={option.value}
                  type="button"
                  aria-pressed={active}
                  onClick={() => handleSelectMode(option.value)}
                  className={cn(
                    "inline-flex items-center justify-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs font-medium transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]",
                    active
                      ? "border-[var(--border-default)] bg-[var(--bg-elevated)] text-[var(--text-primary)] shadow-[var(--shadow-control)]"
                      : "border-transparent text-[var(--text-secondary)] hover:text-[var(--text-primary)]",
                  )}
                >
                  <span>{option.label}</span>
                  <span className="font-mono text-[10px] opacity-70 tabular-nums">
                    {option.count}
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      </header>

      {/* Domain Category Filter Bar */}
      {categoryBuckets.length > 0 && (
        <div
          role="group"
          aria-label="Filter workflows by category"
          className="flex flex-wrap items-center gap-1.5"
        >
          <button
            type="button"
            aria-pressed={effectiveCategoryFilter === "ALL"}
            onClick={() => setCategoryFilter("ALL")}
            className={cn(
              "inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
              effectiveCategoryFilter === "ALL"
                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--text-secondary)] hover:border-[var(--border-default)] hover:text-[var(--text-primary)]",
            )}
          >
            <LayoutGrid className="h-3.5 w-3.5" />
            <span>All Topics</span>
            <span className="font-mono text-[10px] opacity-75">
              {modeFilteredWorkflows.length}
            </span>
          </button>

          {categoryBuckets.map((bucket) => {
            const Icon = getCategoryIcon(bucket.slug);
            const active = effectiveCategoryFilter === bucket.slug;
            return (
              <button
                key={bucket.slug}
                type="button"
                aria-pressed={active}
                onClick={() => setCategoryFilter(bucket.slug)}
                className={cn(
                  "inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 text-xs font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
                  active
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--text-secondary)] hover:border-[var(--border-default)] hover:text-[var(--text-primary)]",
                )}
              >
                <Icon className="h-3.5 w-3.5" />
                <span>{bucket.label}</span>
                <span className="font-mono text-[10px] opacity-75">
                  {bucket.count}
                </span>
              </button>
            );
          })}
        </div>
      )}

      {/* Conditional Active / Approval Run Banner */}
      {highlightedRun && (
        <div
          className={cn(
            "flex flex-wrap items-center justify-between gap-3 rounded-xl border px-4 py-3 text-xs",
            highlightedRun.state === "AWAITING_APPROVAL"
              ? "border-[color-mix(in_srgb,var(--status-warning)_32%,transparent)] bg-[var(--status-warning-soft)]"
              : "border-[color-mix(in_srgb,var(--status-info)_32%,transparent)] bg-[var(--status-info-soft)]",
          )}
        >
          <div className="flex items-center gap-2.5">
            <span
              className={cn(
                "h-2 w-2 rounded-full animate-pulse",
                highlightedRun.state === "AWAITING_APPROVAL"
                  ? "bg-[var(--status-warning)]"
                  : "bg-[var(--status-info)]",
              )}
            />
            <span>
              <strong className="text-[var(--text-primary)]">
                {highlightedRun.workflowId}
              </strong>{" "}
              <span className="text-[var(--text-secondary)]">
                {highlightedRun.state === "AWAITING_APPROVAL"
                  ? "has a proposed plan waiting for your approval."
                  : "is currently running in the background."}
              </span>
            </span>
          </div>
          <Button
            size="sm"
            variant="primary"
            onClick={() => openExecution(highlightedRun.id)}
          >
            {highlightedRun.state === "AWAITING_APPROVAL"
              ? "Review Plan"
              : "View Progress"}
            <ArrowRight className="h-3.5 w-3.5" />
          </Button>
        </div>
      )}

      {/* Error State */}
      {error && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--status-danger-soft)] px-4 py-3 text-xs"
        >
          <div className="flex items-center gap-2 text-[var(--text-primary)]">
            <AlertCircle className="h-4 w-4 text-[var(--status-danger)]" />
            <span>{error}</span>
          </div>
          <Button size="sm" variant="secondary" onClick={onRefresh}>
            <RefreshCw className="h-3.5 w-3.5" />
            Retry
          </Button>
        </div>
      )}

      {/* Startup & Catalogue Loading State (React Bits ShinyText + Bento Shimmer Skeletons) */}
      {loading && workflows.length === 0 && (
        <div role="status" aria-live="polite" className="space-y-5">
          <div className="relative overflow-hidden rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] px-5 py-4 shadow-[var(--shadow-card)]">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="flex items-center gap-3">
                <div className="relative flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]">
                  <Cpu className="h-4 w-4" />
                  <span
                    aria-hidden="true"
                    className="absolute -right-0.5 -top-0.5 flex h-2.5 w-2.5"
                  >
                    <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-[var(--accent-primary)] opacity-70" />
                    <span className="relative inline-flex h-2.5 w-2.5 rounded-full bg-[var(--accent-primary)]" />
                  </span>
                </div>
                <div>
                  <div className="text-sm font-semibold">
                    <ShinyText
                      text={
                        backendState === "Healthy"
                          ? "Loading workflow catalogue…"
                          : "Starting Deskflow engine…"
                      }
                    />
                  </div>
                  <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
                    {backendState === "Healthy"
                      ? "Syncing installed workflow packages and local capabilities."
                      : "Initializing the local loopback orchestrator — workflows will appear automatically."}
                  </p>
                </div>
              </div>
              <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-2.5 py-1 font-mono text-[11px] text-[var(--text-muted)]">
                <span className="h-1.5 w-1.5 rounded-full bg-[var(--accent-primary)] animate-pulse" />
                127.0.0.1 · Local
              </span>
            </div>
          </div>

          <div className="grid grid-cols-1 gap-5 lg:grid-cols-2 2xl:grid-cols-3">
            {[0, 1, 2].map((idx) => (
              <motion.div
                key={idx}
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ duration: 0.22, delay: idx * 0.06 }}
                className="dap-shimmer-surface h-[320px] rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-3.5 shadow-[var(--shadow-card)]"
              >
                <div className="h-44 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]" />
                <div className="mt-4 flex items-center gap-2">
                  <div className="h-4 w-20 rounded-full bg-[var(--bg-canvas)]" />
                  <div className="h-4 w-16 rounded-full bg-[var(--bg-canvas)]" />
                </div>
                <div className="mt-3 h-4 w-2/3 rounded bg-[var(--bg-canvas)]" />
                <div className="mt-2 h-3 w-5/6 rounded bg-[var(--bg-canvas)]" />
              </motion.div>
            ))}
          </div>
        </div>
      )}

      {/* Backend Unavailable / Startup Failed Recovery State */}
      {!loading &&
        workflows.length === 0 &&
        !error &&
        (backendState === "Error" || backendState === "Unhealthy") && (
          <div
            role="alert"
            className="flex flex-col items-center justify-center rounded-2xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--bg-surface)] px-6 py-14 text-center shadow-[var(--shadow-card)]"
          >
            <AlertCircle className="mb-3 h-7 w-7 text-[var(--status-danger)]" />
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              Local engine didn&apos;t finish starting
            </h2>
            <p className="mt-1 max-w-md text-xs text-[var(--text-secondary)]">
              {backendError ||
                "The local Deskflow orchestrator is not responding yet. Restart the engine or check System diagnostics."}
            </p>
            <div className="mt-4 flex items-center gap-2">
              {onRestartBackend && (
                <Button
                  variant="primary"
                  size="sm"
                  disabled={restartingBackend}
                  onClick={onRestartBackend}
                >
                  <RefreshCw
                    className={cn(
                      "h-3.5 w-3.5",
                      restartingBackend && "animate-spin",
                    )}
                  />
                  {restartingBackend
                    ? "Restarting Engine…"
                    : "Restart Local Engine"}
                </Button>
              )}
              <Button variant="secondary" size="sm" onClick={onRefresh}>
                Retry
              </Button>
            </div>
          </div>
        )}

      {/* Empty State */}
      {!loading &&
        workflows.length === 0 &&
        !error &&
        backendState !== "Error" &&
        backendState !== "Unhealthy" && (
          <div className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-6 py-16 text-center">
            <SlidersHorizontal className="mb-3 h-7 w-7 text-[var(--text-muted)]" />
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              No workflows available yet
            </h2>
            <p className="mt-1 max-w-sm text-xs text-[var(--text-secondary)]">
              Once the local orchestrator finishes starting, installed workflow
              packages will appear here automatically.
            </p>
            <Button
              variant="secondary"
              size="sm"
              className="mt-4"
              onClick={onRefresh}
            >
              <RefreshCw className="h-3.5 w-3.5" />
              Refresh Catalogue
            </Button>
          </div>
        )}

      {/* Filtered Empty State */}
      {!loading && workflows.length > 0 && filteredWorkflows.length === 0 && (
        <div className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-6 py-14 text-center">
          <p className="text-sm font-medium text-[var(--text-primary)]">
            No workflows match your active filters.
          </p>
          <p className="mt-1 text-xs text-[var(--text-secondary)]">
            Try switching back to All workflow types or selecting All Topics.
          </p>
          <Button
            variant="secondary"
            size="sm"
            className="mt-4"
            onClick={resetFilters}
          >
            Reset Filters
          </Button>
        </div>
      )}

      {/* Huge Workflow Widget Bento Grid */}
      {filteredWorkflows.length > 0 && (
        <div className="grid grid-cols-1 gap-5 lg:grid-cols-2 2xl:grid-cols-3">
          {filteredWorkflows.map((wf, index) => (
            <motion.div
              key={`${wf.id}@${wf.version}`}
              initial={{ opacity: 0, y: 8 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{
                duration: 0.2,
                delay: Math.min(index * 0.04, 0.24),
                ease: "easeOut",
              }}
            >
              <WorkflowWidgetCard workflow={wf} onSelect={openWorkflowConfig} />
            </motion.div>
          ))}
        </div>
      )}
    </div>
  );
}
