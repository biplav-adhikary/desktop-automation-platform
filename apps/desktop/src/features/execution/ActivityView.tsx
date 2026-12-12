import {
  Activity,
  AlertCircle,
  CheckCircle2,
  Pause,
  Play,
  RotateCcw,
  Square,
} from "lucide-react";
import { useState } from "react";
import type {
  ActionJournalRecord,
  ApprovalDecisionPayload,
  DocumentSearchResult,
  ExecutionEventRecord,
  ExecutionResponse,
  ExecutionState,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn } from "@/lib/cn";
import { formatExecutionState, formatRelativeTime } from "@/lib/format";
import { ApprovalCard } from "./ApprovalCard";
import { DocumentResultsView } from "./DocumentResultsView";
import { ExecutionTimeline } from "./ExecutionTimeline";

function extractDocumentSearchResult(
  summary?: Record<string, unknown> | null,
): DocumentSearchResult | null {
  if (!summary) return null;
  const raw = summary.documentSearchResult;
  if (!raw || typeof raw !== "object") return null;
  const candidate = raw as Partial<DocumentSearchResult>;
  if (
    !Array.isArray(candidate.matches) ||
    typeof candidate.query !== "string"
  ) {
    return null;
  }
  return candidate as DocumentSearchResult;
}

type RunFilter = "ALL" | "APPROVAL" | "ACTIVE" | "DONE";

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
  executions: ExecutionResponse[];
  activeExecution: ExecutionResponse | null;
  events: ExecutionEventRecord[];
  journal: ActionJournalRecord[];
  platformHint?: string | null;
  actionPending: boolean;
  actionError: string | null;
  onSelectExecution: (executionId: string) => void;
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
}

export function ActivityView({
  executions,
  activeExecution,
  events,
  journal,
  platformHint,
  actionPending,
  actionError,
  onSelectExecution,
  onDecideApproval,
  onPause,
  onResume,
  onCancel,
  onUndo,
  onGoToWorkflows,
}: ActivityViewProps) {
  const [filter, setFilter] = useState<RunFilter>("ALL");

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

  const canUndo =
    activeExecution !== null &&
    (activeExecution.state === "SUCCEEDED" ||
      activeExecution.state === "FAILED" ||
      activeExecution.state === "CANCELLED") &&
    journal.some(
      (entry) =>
        entry.status === "RECORDED" && entry.reversibility === "REVERSIBLE",
    );

  const alreadyUndone =
    activeExecution !== null &&
    journal.length > 0 &&
    journal.every(
      (entry) =>
        entry.status === "COMPENSATED" || entry.reversibility !== "REVERSIBLE",
    ) &&
    journal.some((entry) => entry.status === "COMPENSATED");

  const recordedMovesCount = journal.filter(
    (entry) =>
      entry.status === "RECORDED" && entry.capabilityId.includes("move"),
  ).length;

  const documentSearchResult = extractDocumentSearchResult(
    activeExecution?.summary,
  );

  return (
    <div className="flex flex-col lg:h-full lg:flex-row lg:overflow-hidden">
      {/* Left Master Rail */}
      <aside className="flex w-full shrink-0 flex-col border-b border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-4 lg:h-full lg:min-h-0 lg:w-80 lg:border-b-0 lg:border-r">
        <div className="mb-3 flex items-center justify-between">
          <h1 className="text-[15px] font-semibold text-[var(--text-primary)]">
            Activity
          </h1>
          <span className="tabular-nums text-xs text-[var(--text-muted)]">
            {executions.length} run(s)
          </span>
        </div>

        <Tabs
          value={filter}
          onValueChange={(value) => setFilter(value as RunFilter)}
          className="mb-3"
        >
          <TabsList className="grid w-full grid-cols-4 bg-[var(--bg-sidebar)]">
            <TabsTrigger value="ALL" className="px-1.5 text-[11px]">
              All
            </TabsTrigger>
            <TabsTrigger value="APPROVAL" className="px-1.5 text-[11px]">
              Approvals
            </TabsTrigger>
            <TabsTrigger value="ACTIVE" className="px-1.5 text-[11px]">
              Active
            </TabsTrigger>
            <TabsTrigger value="DONE" className="px-1.5 text-[11px]">
              Done
            </TabsTrigger>
          </TabsList>
        </Tabs>

        <ScrollArea className="max-h-[200px] lg:max-h-none lg:min-h-0 lg:flex-1">
          {filteredRuns.length === 0 ? (
            <div className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-4 py-8 text-center text-xs text-[var(--text-muted)]">
              No runs match this filter.
            </div>
          ) : (
            <div className="space-y-2 pr-1">
              {filteredRuns.map((run) => {
                const selected = activeExecution?.id === run.id;
                const scopePath = run.scope.allowedPaths[0];
                return (
                  <button
                    key={run.id}
                    type="button"
                    onClick={() => onSelectExecution(run.id)}
                    className={cn(
                      "w-full rounded-xl border p-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
                      selected
                        ? "border-[var(--accent-primary)] bg-[var(--bg-elevated)] shadow-[var(--shadow-card)] ring-1 ring-[var(--accent-border)]"
                        : "border-[var(--border-default)] bg-[var(--bg-surface)] shadow-[var(--shadow-control)] hover:border-[var(--border-strong)] hover:bg-[var(--bg-elevated)]",
                    )}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="truncate text-xs font-semibold text-[var(--text-primary)]">
                        {run.workflowId}
                      </span>
                      <Badge variant={stateBadgeVariant(run.state)}>
                        {formatExecutionState(run.state)}
                      </Badge>
                    </div>
                    <div className="mt-1.5 flex items-center justify-between gap-2 text-[11px] text-[var(--text-muted)]">
                      <span className="truncate font-mono">
                        {scopePath ?? `#${run.id.slice(0, 8)}`}
                      </span>
                      <span className="shrink-0 tabular-nums">
                        {formatRelativeTime(run.updatedAt)}
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </ScrollArea>
      </aside>

      {/* Right Detail Stage */}
      <div className="min-w-0 flex-1 p-4 sm:p-6 lg:h-full lg:overflow-y-auto lg:p-8">
        {!activeExecution ? (
          <div className="mx-auto flex max-w-md flex-col items-center justify-center rounded-2xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-6 py-16 text-center shadow-[var(--shadow-card)]">
            <Activity className="mb-3 h-7 w-7 text-[var(--text-muted)]" />
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              No execution selected
            </h2>
            <p className="mt-1 text-xs text-[var(--text-secondary)]">
              Start a workflow from Home or pick a recent run from the left rail
              to inspect its timeline, approvals, and undo history.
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
          <div className="mx-auto max-w-4xl space-y-5">
            {/* Execution Header */}
            <header className="flex flex-wrap items-start justify-between gap-4">
              <div className="min-w-0 flex-1">
                <div className="flex flex-wrap items-center gap-2.5">
                  <h2 className="truncate text-lg font-semibold tracking-[-0.01em] text-[var(--text-primary)]">
                    {activeExecution.workflowId}
                  </h2>
                  <Badge variant={stateBadgeVariant(activeExecution.state)}>
                    {formatExecutionState(activeExecution.state)}
                  </Badge>
                </div>
                <div className="mt-1 flex flex-wrap items-center gap-2 font-mono text-xs text-[var(--text-muted)]">
                  <span>#{activeExecution.id.slice(0, 10)}</span>
                  {activeExecution.scope.allowedPaths[0] && (
                    <>
                      <span>·</span>
                      <span className="break-all">
                        {activeExecution.scope.allowedPaths[0]}
                      </span>
                    </>
                  )}
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2">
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

            {/* Execution Failure Detail */}
            {activeExecution.error && (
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
            )}

            {/* Pending Approval / Organization Plan Preview */}
            {activeExecution.state === "AWAITING_APPROVAL" &&
              activeExecution.pendingApproval && (
                <ApprovalCard
                  approval={activeExecution.pendingApproval}
                  submitting={actionPending}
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
                  All reversible file operations for this run have been restored
                  to their original locations.
                </span>
              </div>
            )}

            {/* Verified Document Finder Results */}
            {documentSearchResult && (
              <DocumentResultsView
                executionId={activeExecution.id}
                result={documentSearchResult}
                platformHint={platformHint}
              />
            )}

            {/* Timeline & Collapsible Journal */}
            <ExecutionTimeline events={events} journal={journal} />
          </div>
        )}
      </div>
    </div>
  );
}
