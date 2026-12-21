import {
  Activity,
  AlertCircle,
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Maximize2,
  Minimize2,
  PanelRightClose,
  Pause,
  Play,
  RotateCcw,
  Square,
} from "lucide-react";
import { AnimatePresence, motion } from "motion/react";
import { useCallback, useEffect, useRef, useState } from "react";
import type {
  ActionJournalRecord,
  AiAuditBrief,
  ApprovalDecisionPayload,
  ComparisonReport,
  ExecutionEventRecord,
  ExecutionResponse,
  ExecutionState,
  FolderAuditReport,
  OrganizationApplyResult,
  OrganizationFailedMoveItem,
  OrganizationPlan,
  WorkflowSummary,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn } from "@/lib/cn";
import {
  formatCategory,
  formatExecutionState,
  formatRelativeTime,
} from "@/lib/format";
import { AiErrorFallbackCard, isAiModelError } from "./AiErrorFallbackCard";
import { ApprovalCard } from "./ApprovalCard";
import { ComparisonReportView } from "./ComparisonReportView";
import { ExecutionTimeline } from "./ExecutionTimeline";
import {
  type FolderAuditEntry,
  FolderAuditReportView,
} from "./FolderAuditReportView";
import { OrganizationPlanPreview } from "./OrganizationPlanPreview";

function extractFolderAuditReport(
  execution: ExecutionResponse | null,
): FolderAuditReport | null {
  if (!execution || execution.workflowId !== "folder-audit") return null;
  const fromSummary = execution.summary?.folderAuditReport;
  if (
    fromSummary &&
    typeof fromSummary === "object" &&
    "reportId" in fromSummary &&
    "health" in fromSummary
  ) {
    return fromSummary as FolderAuditReport;
  }
  // Also recover deterministic report from checkpoint if a subsequent optional AI step failed.
  const steps = execution.checkpoint?.steps;
  if (!steps || typeof steps !== "object") return null;
  const analyzeStep = (steps as Record<string, unknown>).analyze_folder;
  if (!analyzeStep || typeof analyzeStep !== "object") return null;
  const result = (analyzeStep as Record<string, unknown>).result;
  if (
    result &&
    typeof result === "object" &&
    "reportId" in result &&
    "health" in result
  ) {
    return result as FolderAuditReport;
  }
  return null;
}

function extractAiAuditBrief(
  execution: ExecutionResponse | null,
): AiAuditBrief | null {
  if (!execution || execution.workflowId !== "folder-audit") return null;
  const fromSummary = execution.summary?.aiAuditBrief;
  if (
    fromSummary &&
    typeof fromSummary === "object" &&
    "executiveSummary" in fromSummary
  ) {
    return fromSummary as AiAuditBrief;
  }
  const steps = execution.checkpoint?.steps;
  if (!steps || typeof steps !== "object") return null;
  const verifyStep = (steps as Record<string, unknown>).verify_ai_brief;
  if (!verifyStep || typeof verifyStep !== "object") return null;
  const result = (verifyStep as Record<string, unknown>).result;
  if (result && typeof result === "object" && "executiveSummary" in result) {
    return result as AiAuditBrief;
  }
  return null;
}

function extractFolderAuditEntries(
  execution: ExecutionResponse | null,
): FolderAuditEntry[] | null {
  if (!execution || execution.state !== "SUCCEEDED") return null;
  if (execution.workflowId !== "folder-audit") return null;
  const steps = execution.checkpoint?.steps;
  if (!steps || typeof steps !== "object") return null;
  const listStep = (steps as Record<string, unknown>).list_entries;
  if (!listStep || typeof listStep !== "object") return null;
  const result = (listStep as Record<string, unknown>).result;
  if (!result || typeof result !== "object") return null;
  const rawEntries = (result as Record<string, unknown>).entries;
  if (!Array.isArray(rawEntries)) return null;
  return rawEntries
    .filter((item): item is Record<string, unknown> =>
      Boolean(item && typeof item === "object"),
    )
    .map((item) => ({
      name: typeof item.name === "string" ? item.name : "",
      path: typeof item.path === "string" ? item.path : "",
      isDir: Boolean(item.isDir),
      sizeBytes: typeof item.sizeBytes === "number" ? item.sizeBytes : 0,
    }))
    .filter((item) => item.name.length > 0 && item.path.length > 0);
}

interface OrganizerOutcomeNotes {
  failedMoves: OrganizationFailedMoveItem[];
  skippedReadErrors: OrganizationPlan["skipped"];
  skippedDownloads: OrganizationPlan["skipped"];
  ignoredFiles: OrganizationPlan["skipped"];
  extractionWarnings: OrganizationPlan["warnings"];
  otherWarnings: OrganizationPlan["warnings"];
}

function extractOrganizerOutcomeNotes(
  execution: ExecutionResponse | null,
): OrganizerOutcomeNotes | null {
  if (!execution || execution.state !== "SUCCEEDED") return null;
  if (
    execution.workflowId !== "ai-folder-organizer" &&
    execution.workflowId !== "workspace-organizer"
  ) {
    return null;
  }

  const summary = execution.summary ?? {};
  const steps =
    execution.checkpoint?.steps &&
    typeof execution.checkpoint.steps === "object"
      ? (execution.checkpoint.steps as Record<string, unknown>)
      : {};

  const applyFromSummary =
    summary.applyResult && typeof summary.applyResult === "object"
      ? (summary.applyResult as OrganizationApplyResult)
      : null;
  const applyStep =
    steps.apply_plan && typeof steps.apply_plan === "object"
      ? ((steps.apply_plan as Record<string, unknown>).result as
          OrganizationApplyResult | undefined)
      : undefined;
  const applyResult = applyFromSummary ?? applyStep ?? null;

  const buildPlanResult =
    steps.build_plan && typeof steps.build_plan === "object"
      ? ((steps.build_plan as Record<string, unknown>).result as
          Partial<OrganizationPlan> | undefined)
      : undefined;

  const failedMoves: OrganizationFailedMoveItem[] = Array.isArray(
    applyResult?.failedItems,
  )
    ? applyResult.failedItems
    : [];

  const rawSkipped = Array.isArray(summary.planSkipped)
    ? (summary.planSkipped as OrganizationPlan["skipped"])
    : Array.isArray(applyResult?.planSkipped)
      ? applyResult.planSkipped
      : Array.isArray(buildPlanResult?.skipped)
        ? buildPlanResult.skipped
        : [];

  const rawWarnings = Array.isArray(summary.planWarnings)
    ? (summary.planWarnings as OrganizationPlan["warnings"])
    : Array.isArray(applyResult?.planWarnings)
      ? applyResult.planWarnings
      : Array.isArray(buildPlanResult?.warnings)
        ? buildPlanResult.warnings
        : [];

  const skippedReadErrors = rawSkipped.filter(
    (s) => s.reasonCode === "FILE_READ_ERROR",
  );
  const skippedDownloads = rawSkipped.filter(
    (s) => s.reasonCode === "ACTIVE_DOWNLOAD",
  );
  const ignoredFiles = rawSkipped.filter(
    (s) => s.reasonCode === "IGNORED_BY_PATTERN",
  );
  const extractionWarnings = rawWarnings.filter(
    (w) => w.code === "TEXT_EXTRACTION_SKIPPED",
  );
  const otherWarnings = rawWarnings.filter(
    (w) => w.code !== "TEXT_EXTRACTION_SKIPPED",
  );

  if (
    failedMoves.length === 0 &&
    skippedReadErrors.length === 0 &&
    skippedDownloads.length === 0 &&
    ignoredFiles.length === 0 &&
    extractionWarnings.length === 0 &&
    otherWarnings.length === 0
  ) {
    return null;
  }

  return {
    failedMoves,
    skippedReadErrors,
    skippedDownloads,
    ignoredFiles,
    extractionWarnings,
    otherWarnings,
  };
}

function extractCheckpointPlan(
  execution: ExecutionResponse | null,
): OrganizationPlan | null {
  if (!execution || execution.state === "AWAITING_APPROVAL") return null;
  if (execution.inputs?.dryRunOnly !== true) return null;
  const steps = execution.checkpoint?.steps;
  if (!steps || typeof steps !== "object") return null;
  for (const stepVal of Object.values(steps as Record<string, unknown>)) {
    if (!stepVal || typeof stepVal !== "object") continue;
    const result = (stepVal as Record<string, unknown>).result;
    if (
      result &&
      typeof result === "object" &&
      "planId" in result &&
      "proposedTree" in result &&
      Array.isArray((result as Partial<OrganizationPlan>).proposedTree)
    ) {
      return result as OrganizationPlan;
    }
  }
  return null;
}

function extractComparisonReport(
  execution: ExecutionResponse | null,
): ComparisonReport | null {
  if (!execution || execution.workflowId !== "compare-and-decide") return null;
  const fromSummary = execution.summary?.comparisonReport;
  if (
    fromSummary &&
    typeof fromSummary === "object" &&
    "sanitizedHtml" in fromSummary &&
    "reportId" in fromSummary
  ) {
    return fromSummary as ComparisonReport;
  }
  const steps = execution.checkpoint?.steps;
  if (!steps || typeof steps !== "object") return null;
  const verifyStep = (steps as Record<string, unknown>).verify_and_sanitize;
  if (!verifyStep || typeof verifyStep !== "object") return null;
  const result = (verifyStep as Record<string, unknown>).result;
  if (
    result &&
    typeof result === "object" &&
    "sanitizedHtml" in result &&
    "reportId" in result
  ) {
    return result as ComparisonReport;
  }
  return null;
}

type RunFilter = "ALL" | "APPROVAL" | "ACTIVE" | "DONE";
type ActivityLayoutMode = "split" | "focus" | "list";

const PANEL_EASE = [0.22, 1, 0.36, 1] as const;

function useIsWideLayout(): boolean {
  const [isWide, setIsWide] = useState<boolean>(() => {
    if (
      typeof window === "undefined" ||
      typeof window.matchMedia !== "function"
    ) {
      return true;
    }
    return window.matchMedia("(min-width: 1024px)").matches;
  });

  useEffect(() => {
    if (
      typeof window === "undefined" ||
      typeof window.matchMedia !== "function"
    ) {
      return;
    }
    const mq = window.matchMedia("(min-width: 1024px)");
    const onChange = (event: MediaQueryListEvent) => setIsWide(event.matches);
    setIsWide(mq.matches);
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);

  return isWide;
}

function stateBadgeVariant(state: ExecutionState) {
  switch (state) {
    case "SUCCEEDED":
      return "success" as const;
    case "AWAITING_APPROVAL":
    case "AWAITING_PERMISSION":
    case "PAUSED":
      return "warning" as const;
    case "FAILED":
    case "CANCELLED":
      return "danger" as const;
    case "RUNNING":
    case "COMPENSATING":
    case "VALIDATING":
    case "QUEUED":
      return "info" as const;
  }
}

export interface ActivityViewProps {
  workflows?: WorkflowSummary[];
  executions: ExecutionResponse[];
  activeExecution: ExecutionResponse | null;
  events: ExecutionEventRecord[];
  journal: ActionJournalRecord[];
  platformHint?: string | null;
  actionPending: boolean;
  actionError: string | null;
  refiningPlan?: boolean;
  refinePlanError?: string | null;
  refiningReport?: boolean;
  refineReportError?: string | null;
  retryingExecution?: boolean;
  onSelectExecution: (executionId: string) => void;
  onRefinePlan?: (executionId: string, instruction: string) => void;
  onRefineReport?: (executionId: string, instruction: string) => void;
  onRetryExecution?: (execution: ExecutionResponse) => void;
  onOpenSettings?: () => void;
  onDecideApproval: (
    executionId: string,
    approvalId: string,
    payload: ApprovalDecisionPayload,
  ) => void;
  onPause: (executionId: string) => void;
  onResume: (executionId: string) => void;
  onCancel: (executionId: string) => void;
  onUndo: (executionId: string) => void;
  onGoToWorkflows: () => void;
  onHandoffWorkflow?: (
    workflowId: string,
    prefillInputs?: Record<string, unknown>,
  ) => void;
}

export function ActivityView({
  workflows = [],
  executions,
  activeExecution,
  events,
  journal,
  platformHint,
  actionPending,
  actionError,
  refiningPlan = false,
  refinePlanError = null,
  refiningReport = false,
  refineReportError = null,
  retryingExecution = false,
  onSelectExecution,
  onRefinePlan,
  onRefineReport,
  onRetryExecution,
  onOpenSettings,
  onDecideApproval,
  onPause,
  onResume,
  onCancel,
  onUndo,
  onGoToWorkflows,
  onHandoffWorkflow,
}: ActivityViewProps) {
  const [filter, setFilter] = useState<RunFilter>("ALL");
  const [layoutMode, setLayoutMode] = useState<ActivityLayoutMode>("split");
  const [showSkippedDetails, setShowSkippedDetails] = useState(false);
  const isWideLayout = useIsWideLayout();
  const listScrollRef = useRef<HTMLDivElement | null>(null);
  const [scrollEdge, setScrollEdge] = useState({ top: false, bottom: false });

  const filteredRuns = executions.filter((run) => {
    if (filter === "APPROVAL") return run.state === "AWAITING_APPROVAL";
    if (filter === "ACTIVE") {
      return (
        run.state === "RUNNING" ||
        run.state === "QUEUED" ||
        run.state === "VALIDATING" ||
        run.state === "PAUSED" ||
        run.state === "COMPENSATING"
      );
    }
    if (filter === "DONE") {
      return (
        run.state === "SUCCEEDED" ||
        run.state === "FAILED" ||
        run.state === "CANCELLED"
      );
    }
    return true;
  });

  const updateScrollFades = useCallback(() => {
    const el = listScrollRef.current;
    if (!el) return;
    const hasTop = el.scrollTop > 6;
    const hasBottom = el.scrollTop + el.clientHeight < el.scrollHeight - 6;
    setScrollEdge((prev) =>
      prev.top === hasTop && prev.bottom === hasBottom
        ? prev
        : { top: hasTop, bottom: hasBottom },
    );
  }, []);

  useEffect(() => {
    updateScrollFades();
    const el = listScrollRef.current;
    if (!el || typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver(() => updateScrollFades());
    observer.observe(el);
    return () => observer.disconnect();
  }, [filteredRuns.length, layoutMode, updateScrollFades]);

  const effectiveMode: ActivityLayoutMode =
    !activeExecution && layoutMode === "focus" ? "split" : layoutMode;

  const showList = effectiveMode !== "focus";
  const showDetail = effectiveMode !== "list";

  const activeRunIndex = activeExecution
    ? filteredRuns.findIndex((run) => run.id === activeExecution.id)
    : -1;
  const prevRun =
    activeRunIndex > 0 ? filteredRuns[activeRunIndex - 1] : undefined;
  const nextRun =
    activeRunIndex >= 0 && activeRunIndex < filteredRuns.length - 1
      ? filteredRuns[activeRunIndex + 1]
      : undefined;

  const handleRunClick = (runId: string) => {
    if (effectiveMode === "list") {
      onSelectExecution(runId);
      setLayoutMode("split");
      return;
    }
    if (activeExecution?.id === runId && effectiveMode === "split") {
      // Clicking the active run toggles details closed for an uncluttered list view.
      setLayoutMode("list");
      return;
    }
    onSelectExecution(runId);
  };

  const handleRunDoubleClick = (runId: string) => {
    onSelectExecution(runId);
    setLayoutMode("focus");
  };

  const workflowNameFor = (workflowId: string) =>
    workflows.find((wf) => wf.id === workflowId)?.name ??
    formatCategory(workflowId);

  const reversibleMutations = journal.filter(
    (entry) =>
      entry.reversibility === "REVERSIBLE" &&
      entry.effectClass.toUpperCase() !== "READ",
  );

  const canUndo =
    activeExecution !== null &&
    (activeExecution.state === "SUCCEEDED" ||
      activeExecution.state === "FAILED" ||
      activeExecution.state === "CANCELLED") &&
    reversibleMutations.some((entry) => entry.status === "RECORDED");

  const alreadyUndone =
    activeExecution !== null &&
    reversibleMutations.length > 0 &&
    reversibleMutations.every((entry) => entry.status === "COMPENSATED");

  const recordedMovesCount = reversibleMutations.filter(
    (entry) =>
      entry.status === "RECORDED" && entry.capabilityId.includes("move"),
  ).length;

  const isReadOnlyCompleted =
    activeExecution !== null &&
    activeExecution.state === "SUCCEEDED" &&
    !canUndo &&
    !alreadyUndone;

  const comparisonReport = extractComparisonReport(activeExecution);
  const dryRunPlan = extractCheckpointPlan(activeExecution);
  const organizerNotes = extractOrganizerOutcomeNotes(activeExecution);
  const folderAuditReport = extractFolderAuditReport(activeExecution);
  const aiAuditBrief = extractAiAuditBrief(activeExecution);
  const folderAuditEntries = folderAuditReport
    ? null
    : extractFolderAuditEntries(activeExecution);

  return (
    <div className="flex h-full min-h-0 w-full min-w-0 flex-col overflow-hidden lg:flex-row">
      {/* Master Activity List (glides smoothly in lockstep with Detail stage) */}
      <AnimatePresence initial={false}>
        {showList && (
          <motion.aside
            key={
              isWideLayout
                ? "activity-master-rail-wide"
                : "activity-master-rail-narrow"
            }
            initial={
              isWideLayout
                ? { width: 0, height: "100%", opacity: 0 }
                : { width: "100%", height: 0, opacity: 0 }
            }
            animate={
              effectiveMode === "list"
                ? isWideLayout
                  ? { width: "100%", height: "100%", opacity: 1 }
                  : { width: "100%", height: "100%", opacity: 1 }
                : isWideLayout
                  ? { width: 320, height: "100%", opacity: 1 }
                  : { width: "100%", height: "38%", opacity: 1 }
            }
            exit={
              isWideLayout
                ? { width: 0, height: "100%", opacity: 0 }
                : { width: "100%", height: 0, opacity: 0 }
            }
            transition={{ duration: 0.24, ease: PANEL_EASE }}
            aria-label="Activity runs list"
            className={cn(
              "flex min-h-0 min-w-0 max-w-full shrink-0 flex-col overflow-hidden bg-[var(--bg-canvas)]",
              effectiveMode === "list"
                ? "h-full w-full flex-1"
                : "w-full border-b border-[var(--border-subtle)] lg:h-full lg:border-b-0 lg:border-r",
            )}
          >
            <div
              className={cn(
                "flex h-full min-h-0 min-w-0 max-w-full flex-1 flex-col p-4",
                effectiveMode === "list"
                  ? "mx-auto w-full max-w-4xl"
                  : "w-full lg:w-80",
              )}
            >
              <div className="mb-3 flex shrink-0 items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <h1 className="text-[15px] font-semibold text-[var(--text-primary)]">
                    Activity
                  </h1>
                  <span className="rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-2 py-0.5 tabular-nums text-[11px] font-medium text-[var(--text-secondary)]">
                    {executions.length} run(s)
                  </span>
                </div>

                {effectiveMode === "list" && activeExecution && (
                  <Button
                    type="button"
                    size="sm"
                    variant="secondary"
                    onClick={() => setLayoutMode("split")}
                    className="h-7 px-2.5 text-[11px]"
                  >
                    Show Details
                  </Button>
                )}
              </div>

              <Tabs
                value={filter}
                onValueChange={(value) => setFilter(value as RunFilter)}
                className="mb-3 w-full min-w-0 shrink-0"
              >
                <TabsList className="grid w-full min-w-0 grid-cols-4 bg-[var(--bg-sidebar)]">
                  <TabsTrigger
                    value="ALL"
                    className="min-w-0 truncate px-1.5 text-[11px]"
                  >
                    All
                  </TabsTrigger>
                  <TabsTrigger
                    value="APPROVAL"
                    className="min-w-0 truncate px-1.5 text-[11px]"
                  >
                    Approvals
                  </TabsTrigger>
                  <TabsTrigger
                    value="ACTIVE"
                    className="min-w-0 truncate px-1.5 text-[11px]"
                  >
                    Active
                  </TabsTrigger>
                  <TabsTrigger
                    value="DONE"
                    className="min-w-0 truncate px-1.5 text-[11px]"
                  >
                    Done
                  </TabsTrigger>
                </TabsList>
              </Tabs>

              {/* Scrollable list with subtle edge fade masks */}
              <div className="relative min-h-0 min-w-0 flex-1">
                <div
                  aria-hidden="true"
                  className={cn(
                    "pointer-events-none absolute inset-x-0 top-0 z-10 h-6 bg-gradient-to-b from-[var(--bg-canvas)] to-transparent transition-opacity duration-200",
                    scrollEdge.top ? "opacity-100" : "opacity-0",
                  )}
                />

                <div
                  ref={listScrollRef}
                  onScroll={updateScrollFades}
                  className="dap-scroll h-full overflow-x-hidden overflow-y-auto overscroll-contain pr-1"
                >
                  {filteredRuns.length === 0 ? (
                    <div className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-4 py-8 text-center text-xs text-[var(--text-secondary)]">
                      No runs match this filter.
                    </div>
                  ) : (
                    <div className="space-y-2 pb-2">
                      {filteredRuns.map((run, index) => {
                        const selected =
                          activeExecution?.id === run.id && showDetail;
                        const scopePath = run.scope.allowedPaths[0];
                        return (
                          <motion.div
                            key={run.id}
                            initial={{ opacity: 0, y: 6 }}
                            animate={{ opacity: 1, y: 0 }}
                            transition={{
                              duration: 0.16,
                              delay: Math.min(index * 0.025, 0.15),
                              ease: "easeOut",
                            }}
                            className="relative"
                          >
                            <button
                              type="button"
                              aria-pressed={selected}
                              onClick={() => handleRunClick(run.id)}
                              onDoubleClick={() => handleRunDoubleClick(run.id)}
                              title={
                                selected
                                  ? "Click to hide details · Double-click for Focus View"
                                  : "Click to inspect · Double-click for Focus View"
                              }
                              className={cn(
                                "group relative block w-full min-w-0 overflow-hidden rounded-xl border p-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
                                selected
                                  ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)] shadow-[var(--shadow-card)] ring-1 ring-[var(--accent-border)]"
                                  : "border-[var(--border-default)] bg-[var(--bg-surface)] shadow-[var(--shadow-control)] hover:border-[var(--border-strong)] hover:bg-[var(--bg-elevated)]",
                              )}
                            >
                              {selected && (
                                <motion.span
                                  layoutId="activity-active-bar"
                                  transition={{
                                    type: "spring",
                                    stiffness: 420,
                                    damping: 32,
                                  }}
                                  aria-hidden="true"
                                  className="absolute inset-y-2 left-0 w-1 rounded-r-full bg-[var(--accent-primary)]"
                                />
                              )}

                              <div className="flex min-w-0 items-center justify-between gap-2 pl-1">
                                <span className="min-w-0 truncate text-xs font-semibold text-[var(--text-primary)]">
                                  {workflowNameFor(run.workflowId)}
                                </span>
                                <Badge
                                  variant={stateBadgeVariant(run.state)}
                                  className="shrink-0"
                                >
                                  {formatExecutionState(run.state)}
                                </Badge>
                              </div>
                              <div className="mt-1.5 flex min-w-0 items-center justify-between gap-2 pl-1 text-[11px] text-[var(--text-secondary)]">
                                <span className="min-w-0 truncate font-mono">
                                  {scopePath ?? `#${run.id.slice(0, 8)}`}
                                </span>
                                <span className="shrink-0 tabular-nums text-[var(--text-muted)]">
                                  {formatRelativeTime(run.updatedAt)}
                                </span>
                              </div>
                            </button>
                          </motion.div>
                        );
                      })}
                    </div>
                  )}
                </div>

                <div
                  aria-hidden="true"
                  className={cn(
                    "pointer-events-none absolute inset-x-0 bottom-0 z-10 h-7 bg-gradient-to-t from-[var(--bg-canvas)] to-transparent transition-opacity duration-200",
                    scrollEdge.bottom ? "opacity-100" : "opacity-0",
                  )}
                />
              </div>
            </div>
          </motion.aside>
        )}
      </AnimatePresence>

      {/* Right Detail Stage (independently scrollable; expands to 100% width in Focus Mode) */}
      {showDetail && (
        <div className="dap-scroll min-h-0 min-w-0 flex-1 overflow-y-auto overscroll-contain p-4 sm:p-6 lg:p-8">
          {!activeExecution ? (
            <div className="mx-auto flex max-w-md flex-col items-center justify-center rounded-2xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-6 py-16 text-center shadow-[var(--shadow-card)]">
              <Activity className="mb-3 h-7 w-7 text-[var(--text-muted)]" />
              <h2 className="text-sm font-semibold text-[var(--text-primary)]">
                No execution selected
              </h2>
              <p className="mt-1 text-xs text-[var(--text-secondary)]">
                Start a workflow from Home or pick a recent run from the
                Activity list to inspect its timeline, approvals, and undo
                history.
              </p>
              <Button
                variant="primary"
                size="sm"
                className="mt-4"
                onClick={onGoToWorkflows}
              >
                Browse Workflows
              </Button>
            </div>
          ) : (
            <div
              className={cn(
                "mx-auto w-full min-w-0 transition-[max-width] duration-200 ease-out",
                effectiveMode === "focus" ? "max-w-5xl" : "max-w-4xl",
              )}
            >
              {/* Focus Mode Navigation Bar (glides in smoothly with the rail collapse) */}
              <AnimatePresence initial={false}>
                {effectiveMode === "focus" && (
                  <motion.div
                    key="focus-nav-bar"
                    initial={{ height: 0, opacity: 0, marginBottom: 0 }}
                    animate={{ height: "auto", opacity: 1, marginBottom: 20 }}
                    exit={{ height: 0, opacity: 0, marginBottom: 0 }}
                    transition={{ duration: 0.22, ease: PANEL_EASE }}
                    className="overflow-hidden"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[var(--border-default)] bg-[var(--bg-surface)] px-3 py-2 shadow-[var(--shadow-control)]">
                      <Button
                        type="button"
                        size="sm"
                        variant="ghost"
                        className="h-7 px-2 text-xs"
                        onClick={() => setLayoutMode("split")}
                      >
                        <ArrowLeft className="h-3.5 w-3.5" />
                        All Activity ({executions.length})
                      </Button>

                      {filteredRuns.length > 1 && (
                        <div className="flex items-center gap-1.5">
                          <span className="tabular-nums text-[11px] text-[var(--text-secondary)]">
                            {activeRunIndex >= 0
                              ? `${activeRunIndex + 1} / ${filteredRuns.length}`
                              : `${filteredRuns.length} runs`}
                          </span>
                          <Button
                            type="button"
                            size="sm"
                            variant="secondary"
                            className="h-7 w-7 p-0"
                            aria-label="Previous run"
                            disabled={!prevRun}
                            onClick={() =>
                              prevRun && onSelectExecution(prevRun.id)
                            }
                          >
                            <ChevronLeft className="h-3.5 w-3.5" />
                          </Button>
                          <Button
                            type="button"
                            size="sm"
                            variant="secondary"
                            className="h-7 w-7 p-0"
                            aria-label="Next run"
                            disabled={!nextRun}
                            onClick={() =>
                              nextRun && onSelectExecution(nextRun.id)
                            }
                          >
                            <ChevronRight className="h-3.5 w-3.5" />
                          </Button>
                        </div>
                      )}
                    </div>
                  </motion.div>
                )}
              </AnimatePresence>

              <AnimatePresence mode="wait" initial={false}>
                <motion.div
                  key={activeExecution.id}
                  initial={{ opacity: 0, y: 6 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -4 }}
                  transition={{ duration: 0.16, ease: "easeOut" }}
                  className="space-y-5"
                >
                  {/* Execution Header */}
                  <header className="flex flex-wrap items-start justify-between gap-4">
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2.5">
                        <h2 className="truncate text-lg font-semibold tracking-[-0.01em] text-[var(--text-primary)]">
                          {workflowNameFor(activeExecution.workflowId)}
                        </h2>
                        <Badge
                          variant={stateBadgeVariant(activeExecution.state)}
                        >
                          {formatExecutionState(activeExecution.state)}
                        </Badge>
                      </div>
                      <div className="mt-1 flex flex-wrap items-center gap-2 font-mono text-xs text-[var(--text-secondary)]">
                        <span>#{activeExecution.id.slice(0, 10)}</span>
                        {activeExecution.scope.allowedPaths[0] && (
                          <>
                            <span className="text-[var(--text-muted)]">·</span>
                            <span className="break-all">
                              {activeExecution.scope.allowedPaths[0]}
                            </span>
                          </>
                        )}
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      {effectiveMode === "split" ? (
                        <>
                          <Button
                            type="button"
                            size="sm"
                            variant="secondary"
                            onClick={() => setLayoutMode("focus")}
                            title="Expand execution details to full width"
                          >
                            <Maximize2 className="h-3.5 w-3.5" />
                            Focus View
                          </Button>
                          <Button
                            type="button"
                            size="sm"
                            variant="ghost"
                            onClick={() => setLayoutMode("list")}
                            title="Hide execution details"
                            aria-label="Hide details"
                          >
                            <PanelRightClose className="h-3.5 w-3.5" />
                          </Button>
                        </>
                      ) : (
                        <Button
                          type="button"
                          size="sm"
                          variant="secondary"
                          onClick={() => setLayoutMode("split")}
                          title="Return to split view with activity list"
                        >
                          <Minimize2 className="h-3.5 w-3.5" />
                          Split View
                        </Button>
                      )}

                      {(activeExecution.state === "RUNNING" ||
                        activeExecution.state === "VALIDATING" ||
                        activeExecution.state === "QUEUED") && (
                        <Button
                          size="sm"
                          variant="secondary"
                          disabled={actionPending}
                          onClick={() => onPause(activeExecution.id)}
                        >
                          <Pause className="h-3.5 w-3.5" />
                          Pause
                        </Button>
                      )}

                      {activeExecution.state === "PAUSED" && (
                        <Button
                          size="sm"
                          variant="primary"
                          disabled={actionPending}
                          onClick={() => onResume(activeExecution.id)}
                        >
                          <Play className="h-3.5 w-3.5" />
                          Resume
                        </Button>
                      )}

                      {(activeExecution.state === "RUNNING" ||
                        activeExecution.state === "PAUSED" ||
                        activeExecution.state === "AWAITING_APPROVAL") && (
                        <Button
                          size="sm"
                          variant="dangerOutline"
                          disabled={actionPending}
                          onClick={() => onCancel(activeExecution.id)}
                        >
                          <Square className="h-3 w-3" />
                          Cancel
                        </Button>
                      )}
                    </div>
                  </header>

                  {actionError && (
                    <div
                      role="alert"
                      className="flex items-center gap-2 rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-4 py-3 text-xs text-[var(--text-primary)]"
                    >
                      <AlertCircle className="h-4 w-4 text-[var(--status-danger)]" />
                      <span>{actionError}</span>
                    </div>
                  )}

                  {/* Execution Failure Detail — rich animated recovery for AI errors */}
                  {activeExecution.error &&
                    (isAiModelError(activeExecution.error) ? (
                      <AiErrorFallbackCard
                        error={activeExecution.error}
                        retrying={retryingExecution}
                        onRetry={
                          onRetryExecution
                            ? () => onRetryExecution(activeExecution)
                            : undefined
                        }
                        onOpenSettings={onOpenSettings}
                      />
                    ) : (
                      <div
                        role="alert"
                        className="space-y-1 rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] p-4 text-xs"
                      >
                        <div className="font-semibold text-[var(--status-danger)]">
                          {activeExecution.error.code ?? "Execution Error"}
                        </div>
                        <div className="text-[var(--text-primary)]">
                          {activeExecution.error.message}
                        </div>
                        {activeExecution.error.recoveryHint && (
                          <div className="text-[var(--text-secondary)]">
                            Hint: {activeExecution.error.recoveryHint}
                          </div>
                        )}
                      </div>
                    ))}

                  {/* Pending Approval / Organization Plan Preview */}
                  {activeExecution.state === "AWAITING_APPROVAL" &&
                    activeExecution.pendingApproval && (
                      <ApprovalCard
                        approval={activeExecution.pendingApproval}
                        submitting={actionPending}
                        refining={refiningPlan}
                        refineError={refinePlanError}
                        onRefine={
                          onRefinePlan
                            ? (instruction) =>
                                onRefinePlan(activeExecution.id, instruction)
                            : undefined
                        }
                        onDecide={(payload) =>
                          onDecideApproval(
                            activeExecution.id,
                            activeExecution.pendingApproval!.id,
                            payload,
                          )
                        }
                      />
                    )}

                  {/* One-Click Undo Banner for Reversible Completed Runs */}
                  {canUndo && (
                    <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] p-4">
                      <div className="flex items-start gap-2.5">
                        <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-success)]" />
                        <div className="text-xs">
                          <div className="font-semibold text-[var(--status-success)]">
                            Completed &amp; Verified
                          </div>
                          <div className="mt-0.5 text-[var(--text-secondary)]">
                            {recordedMovesCount > 0
                              ? `${recordedMovesCount} file move(s) recorded in the local rollback journal.`
                              : "Reversible changes recorded in the local rollback journal."}
                            {organizerNotes &&
                              organizerNotes.failedMoves.length > 0 &&
                              ` ${organizerNotes.failedMoves.length} file(s) skipped due to file lock or move error.`}
                          </div>
                        </div>
                      </div>
                      <Button
                        size="sm"
                        variant="secondary"
                        disabled={actionPending}
                        onClick={() => onUndo(activeExecution.id)}
                      >
                        <RotateCcw className="h-3.5 w-3.5" />
                        {actionPending ? "Restoring…" : "Undo All Changes"}
                      </Button>
                    </div>
                  )}

                  {alreadyUndone && (
                    <div className="flex items-center gap-2 rounded-xl border border-[var(--status-info-border)] bg-[var(--status-info-soft)] px-4 py-3 text-xs text-[var(--text-primary)]">
                      <RotateCcw className="h-4 w-4 text-[var(--status-info)]" />
                      <span>
                        All reversible file operations for this run have been
                        restored to their original locations.
                      </span>
                    </div>
                  )}

                  {isReadOnlyCompleted &&
                    !dryRunPlan &&
                    !comparisonReport &&
                    !folderAuditReport &&
                    !folderAuditEntries && (
                      <div className="flex items-center gap-2.5 rounded-2xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] p-4 text-xs">
                        <CheckCircle2 className="h-4 w-4 shrink-0 text-[var(--status-success)]" />
                        <div>
                          <div className="font-semibold text-[var(--status-success)]">
                            Completed &amp; Verified
                          </div>
                          <div className="mt-0.5 text-[var(--text-secondary)]">
                            Read-only inspection completed — no files were
                            modified.
                          </div>
                        </div>
                      </div>
                    )}

                  {/* Skipped Files & Warnings Summary for Completed Organizer Runs */}
                  {organizerNotes && !dryRunPlan && (
                    <div className="rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] text-xs">
                      <button
                        type="button"
                        onClick={() => setShowSkippedDetails((prev) => !prev)}
                        className="flex w-full items-start justify-between gap-3 px-4 py-3 text-left transition-colors hover:bg-black/5 dark:hover:bg-white/5 cursor-pointer"
                      >
                        <div className="flex items-start gap-2.5">
                          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-warning)]" />
                          <div className="space-y-0.5">
                            <div className="font-semibold text-[var(--status-warning)]">
                              Skipped Files &amp; Run Notes
                            </div>
                            <div className="flex flex-wrap gap-x-2 gap-y-0.5 text-[var(--text-secondary)]">
                              {organizerNotes.failedMoves.length > 0 && (
                                <span>
                                  {organizerNotes.failedMoves.length} file(s)
                                  skipped due to file lock or move error
                                </span>
                              )}
                              {organizerNotes.skippedReadErrors.length > 0 && (
                                <span>
                                  {organizerNotes.skippedReadErrors.length}{" "}
                                  file(s) skipped due to read/access error
                                </span>
                              )}
                              {organizerNotes.extractionWarnings.length > 0 && (
                                <span>
                                  {organizerNotes.extractionWarnings.length}{" "}
                                  file(s) skipped deep text extraction
                                  (organized by filename)
                                </span>
                              )}
                              {organizerNotes.skippedDownloads.length > 0 && (
                                <span>
                                  {organizerNotes.skippedDownloads.length}{" "}
                                  active download(s) skipped
                                </span>
                              )}
                              {organizerNotes.ignoredFiles.length > 0 && (
                                <span>
                                  {organizerNotes.ignoredFiles.length} file(s)
                                  ignored by pattern
                                </span>
                              )}
                              {organizerNotes.otherWarnings.length > 0 && (
                                <span>
                                  {organizerNotes.otherWarnings.length}{" "}
                                  additional note(s)
                                </span>
                              )}
                            </div>
                          </div>
                        </div>
                        {showSkippedDetails ? (
                          <ChevronDown className="mt-0.5 h-4 w-4 shrink-0 text-[var(--text-muted)]" />
                        ) : (
                          <ChevronRight className="mt-0.5 h-4 w-4 shrink-0 text-[var(--text-muted)]" />
                        )}
                      </button>

                      {showSkippedDetails && (
                        <div className="space-y-2 border-t border-[var(--status-warning-border)] px-4 py-3 text-[11px] text-[var(--text-secondary)]">
                          {organizerNotes.failedMoves.map((item, idx) => (
                            <div
                              key={`move-fail-${item.sourcePath ?? idx}`}
                              className="flex flex-wrap items-baseline justify-between gap-2"
                            >
                              <span className="font-mono text-[var(--text-primary)]">
                                {item.fileName ?? item.sourcePath ?? "File"}
                              </span>
                              <span>
                                Skipped move:{" "}
                                {item.reason ?? item.error ?? "OS move error"}
                              </span>
                            </div>
                          ))}
                          {organizerNotes.skippedReadErrors.map((item, idx) => (
                            <div
                              key={`read-err-${item.path ?? idx}`}
                              className="flex flex-wrap items-baseline justify-between gap-2"
                            >
                              <span className="font-mono text-[var(--text-primary)]">
                                {item.fileName ?? item.path ?? "File"}
                              </span>
                              <span>
                                {item.reasonText ?? "Unable to read file"}
                              </span>
                            </div>
                          ))}
                          {organizerNotes.extractionWarnings.map(
                            (warn, idx) => (
                              <div
                                key={`ext-warn-${warn.path ?? warn.fileName ?? idx}`}
                                className="flex flex-wrap items-baseline justify-between gap-2"
                              >
                                <span className="font-mono text-[var(--text-primary)]">
                                  {warn.fileName ?? "Document"}
                                </span>
                                <span>
                                  {warn.message ??
                                    "Skipped deep text extraction"}
                                </span>
                              </div>
                            ),
                          )}
                          {organizerNotes.skippedDownloads.map((item, idx) => (
                            <div
                              key={`dl-skip-${item.path ?? idx}`}
                              className="flex flex-wrap items-baseline justify-between gap-2"
                            >
                              <span className="font-mono text-[var(--text-primary)]">
                                {item.fileName ?? item.path ?? "Download"}
                              </span>
                              <span>
                                {item.reasonText ?? "Active browser download"}
                              </span>
                            </div>
                          ))}
                          {organizerNotes.ignoredFiles.map((item, idx) => (
                            <div
                              key={`ign-skip-${item.path ?? idx}`}
                              className="flex flex-wrap items-baseline justify-between gap-2"
                            >
                              <span className="font-mono text-[var(--text-primary)]">
                                {item.fileName ?? item.path ?? "File"}
                              </span>
                              <span>
                                {item.reasonText ?? "Ignored by user pattern"}
                              </span>
                            </div>
                          ))}
                          {organizerNotes.otherWarnings.map((warn, idx) => (
                            <div key={`other-warn-${idx}`}>
                              {warn.message ?? "Warning"}
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  )}

                  {/* Folder Audit Report (v2 Rich Intelligence or v1 Legacy) */}
                  {(folderAuditReport || folderAuditEntries) && (
                    <FolderAuditReportView
                      executionId={activeExecution.id}
                      rootDirectory={
                        activeExecution.scope.allowedPaths[0] ??
                        String(activeExecution.inputs?.targetDirectory ?? "")
                      }
                      report={folderAuditReport}
                      aiBrief={aiAuditBrief}
                      legacyEntries={folderAuditEntries}
                      platformHint={platformHint}
                      onHandoffWorkflow={onHandoffWorkflow}
                    />
                  )}

                  {/* Read-Only Dry-Run Organization Plan Preview */}
                  {dryRunPlan && (
                    <OrganizationPlanPreview plan={dryRunPlan} readOnly />
                  )}

                  {/* Verified Cross-Window Comparison Report */}
                  {comparisonReport && (
                    <ComparisonReportView
                      executionId={activeExecution.id}
                      report={comparisonReport}
                      refining={refiningReport}
                      refineError={refineReportError}
                      onRefineReport={onRefineReport}
                    />
                  )}

                  {/* Timeline & Collapsible Journal */}
                  <ExecutionTimeline
                    executionState={activeExecution.state}
                    events={events}
                    journal={journal}
                  />
                </motion.div>
              </AnimatePresence>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
