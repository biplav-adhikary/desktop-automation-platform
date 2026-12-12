import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  Circle,
  Clock,
  Loader2,
} from "lucide-react";
import { useState } from "react";
import type {
  ActionJournalRecord,
  ExecutionEventRecord,
  ExecutionState,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import {
  Collapsible,
  CollapsibleContent,
  CollapsibleTrigger,
} from "@/components/ui/collapsible";
import { cn } from "@/lib/cn";
import {
  formatCapabilityName,
  formatRelativeTime,
  formatStepName,
  parseEventCapability,
} from "@/lib/format";

export interface ExecutionTimelineProps {
  executionState?: ExecutionState;
  events: ExecutionEventRecord[];
  journal: ActionJournalRecord[];
}

export function ExecutionTimeline({
  executionState,
  events,
  journal,
}: ExecutionTimelineProps) {
  const [detailsOpen, setDetailsOpen] = useState(false);

  const isExecutionActive =
    executionState === "RUNNING" ||
    executionState === "VALIDATING" ||
    executionState === "QUEUED" ||
    executionState === "COMPENSATING";

  return (
    <div className="space-y-4">
      {/* Stepped Human-Readable Timeline */}
      <section className="space-y-3 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-inset)]">
        <div className="flex items-center justify-between">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-muted)]">
            Execution Timeline
          </h3>
          <span className="tabular-nums text-xs text-[var(--text-muted)]">
            {events.length} event(s)
          </span>
        </div>

        {events.length === 0 ? (
          <p className="py-4 text-center text-xs text-[var(--text-muted)]">
            Waiting for execution events…
          </p>
        ) : (
          <ol className="space-y-2.5">
            {events.map((event, index) => {
              const isLastEvent = index === events.length - 1;
              const isError =
                event.state === "FAILED" || event.type.includes("FAILED");
              const isRunning =
                isLastEvent &&
                isExecutionActive &&
                (event.state === "RUNNING" ||
                  event.state === "VALIDATING" ||
                  event.state === "COMPENSATING");
              const isDone =
                event.state === "SUCCEEDED" ||
                event.type.includes("COMPLETED") ||
                event.type.includes("APPROVED") ||
                event.type.includes("VERIFIED") ||
                (!isLastEvent && event.type.includes("STARTED"));

              const { cleanMessage, capabilityId, capabilityLabel } =
                parseEventCapability(event.message, event.payload);

              return (
                <li
                  key={event.sequence}
                  className="flex items-start justify-between gap-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3.5 py-2.5 text-xs"
                >
                  <div className="flex min-w-0 items-start gap-2.5">
                    {isError ? (
                      <AlertCircle className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--status-danger)]" />
                    ) : isRunning ? (
                      <Loader2 className="mt-0.5 h-3.5 w-3.5 shrink-0 animate-spin text-[var(--status-info)]" />
                    ) : isDone ? (
                      <CheckCircle2 className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--status-success)]" />
                    ) : (
                      <Circle className="mt-1 h-2.5 w-2.5 shrink-0 text-[var(--text-muted)]" />
                    )}
                    <div className="min-w-0 space-y-1">
                      <div className="text-[var(--text-primary)]">
                        {cleanMessage}
                      </div>
                      <div className="flex flex-wrap items-center gap-1.5">
                        {capabilityLabel && capabilityId && (
                          <span className="inline-flex items-center gap-1.5 rounded-md border border-[var(--border-default)] bg-[var(--bg-surface)] px-2 py-0.5 text-[11px]">
                            <span className="font-medium text-[var(--text-primary)]">
                              {capabilityLabel}
                            </span>
                            <span className="font-mono text-[10px] text-[var(--text-muted)]">
                              {capabilityId}
                            </span>
                          </span>
                        )}
                        {event.stepId && (
                          <span className="text-[11px] text-[var(--text-muted)]">
                            {formatStepName(event.stepId)}
                            <span className="ml-1 font-mono text-[10px] opacity-75">
                              ({event.stepId})
                            </span>
                          </span>
                        )}
                      </div>
                    </div>
                  </div>
                  <span className="flex shrink-0 items-center gap-1 tabular-nums text-[11px] text-[var(--text-muted)]">
                    <Clock className="h-3 w-3" />
                    {formatRelativeTime(event.createdAt) ||
                      `#${event.sequence}`}
                  </span>
                </li>
              );
            })}
          </ol>
        )}
      </section>

      {/* Collapsible Execution Journal & Technical Details */}
      {journal.length > 0 && (
        <Collapsible
          open={detailsOpen}
          onOpenChange={setDetailsOpen}
          className="overflow-hidden rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)]"
        >
          <CollapsibleTrigger asChild>
            <button
              type="button"
              className="flex w-full items-center justify-between px-5 py-3.5 text-left text-xs font-semibold text-[var(--text-secondary)] transition-colors hover:bg-[var(--bg-surface-hover)] cursor-pointer"
            >
              <span>
                Execution Journal &amp; Technical Details ({journal.length}{" "}
                recorded actions)
              </span>
              <ChevronDown
                className={cn(
                  "h-4 w-4 transition-transform",
                  detailsOpen && "rotate-180",
                )}
              />
            </button>
          </CollapsibleTrigger>

          <CollapsibleContent className="border-t border-[var(--border-subtle)] p-4">
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-[var(--border-subtle)] text-[11px] text-[var(--text-muted)]">
                    <th className="pb-2 pr-3 font-medium">Capability</th>
                    <th className="pb-2 pr-3 font-medium">Status</th>
                    <th className="pb-2 pr-3 font-medium">Target</th>
                    <th className="pb-2 font-medium">Step</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--border-subtle)]">
                  {journal.map((entry) => {
                    const dest =
                      typeof entry.requestSummary["destination"] === "string"
                        ? entry.requestSummary["destination"]
                        : typeof entry.requestSummary["path"] === "string"
                          ? entry.requestSummary["path"]
                          : "—";
                    return (
                      <tr key={entry.id}>
                        <td className="py-2 pr-3">
                          <div className="font-medium text-[var(--text-primary)]">
                            {formatCapabilityName(entry.capabilityId)}
                          </div>
                          <div className="font-mono text-[10px] text-[var(--text-muted)]">
                            {entry.capabilityId}
                          </div>
                        </td>
                        <td className="py-2 pr-3">
                          <Badge
                            variant={
                              entry.status === "RECORDED"
                                ? "success"
                                : entry.status === "COMPENSATED"
                                  ? "info"
                                  : entry.status === "COMPENSATION_FAILED"
                                    ? "danger"
                                    : "neutral"
                            }
                          >
                            {entry.status}
                          </Badge>
                        </td>
                        <td className="max-w-xs truncate py-2 pr-3 font-mono text-[11px] text-[var(--text-secondary)]">
                          {dest}
                        </td>
                        <td className="py-2 font-mono text-[11px] text-[var(--text-muted)]">
                          {entry.stepId}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </CollapsibleContent>
        </Collapsible>
      )}
    </div>
  );
}
