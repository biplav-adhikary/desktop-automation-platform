import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Cpu,
  Loader2,
  Maximize2,
  MessageSquare,
  Scale,
  Send,
  ShieldCheck,
  Sparkles,
} from "lucide-react";
import { type FormEvent, useEffect, useMemo, useRef, useState } from "react";
import type { ComparisonReport } from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import {
  buildSandboxedSrcDoc,
  resolveReportRevisions,
} from "./comparisonReportUtils";
import { ComparisonStudioModal } from "./ComparisonStudioModal";

export interface ComparisonReportViewProps {
  executionId: string;
  report: ComparisonReport;
  refining?: boolean;
  refineError?: string | null;
  onRefineReport?: (executionId: string, instruction: string) => void;
}

export function ComparisonReportView({
  executionId,
  report,
  refining = false,
  refineError = null,
  onRefineReport,
}: ComparisonReportViewProps) {
  const revisions = useMemo(() => resolveReportRevisions(report), [report]);

  const [activeRevisionIndex, setActiveRevisionIndex] = useState(() =>
    Math.max(0, revisions.length - 1),
  );
  const [studioOpen, setStudioOpen] = useState(false);
  const [warningsExpanded, setWarningsExpanded] = useState(true);
  const [instruction, setInstruction] = useState("");
  const [pendingQuestion, setPendingQuestion] = useState<string | null>(null);
  const [justUpdatedVersion, setJustUpdatedVersion] = useState<number | null>(
    null,
  );

  const previewFrameRef = useRef<HTMLDivElement | null>(null);
  const prevReportIdRef = useRef(report.reportId);
  const prevRevisionCountRef = useRef(revisions.length);

  // Reset active revision to latest when switching between executions
  useEffect(() => {
    if (prevReportIdRef.current !== report.reportId) {
      prevReportIdRef.current = report.reportId;
      prevRevisionCountRef.current = revisions.length;
      setActiveRevisionIndex(Math.max(0, revisions.length - 1));
      setJustUpdatedVersion(null);
      setPendingQuestion(null);
    }
  }, [report.reportId, revisions.length]);

  // When a new refinement revision arrives, auto-switch, announce it, and scroll inline frame into view
  useEffect(() => {
    if (revisions.length > prevRevisionCountRef.current) {
      const latestIdx = revisions.length - 1;
      const latestRev = revisions[latestIdx];
      setActiveRevisionIndex(latestIdx);
      setPendingQuestion(null);
      if (latestRev) {
        setJustUpdatedVersion(latestRev.revisionNumber);
      }
      if (!studioOpen) {
        previewFrameRef.current?.scrollIntoView?.({
          behavior: "smooth",
          block: "nearest",
        });
      }
    }
    prevRevisionCountRef.current = revisions.length;
  }, [revisions, studioOpen]);

  useEffect(() => {
    if (!refining) {
      setPendingQuestion(null);
    }
  }, [refining]);

  useEffect(() => {
    if (justUpdatedVersion === null) return;
    const timer = window.setTimeout(() => setJustUpdatedVersion(null), 4000);
    return () => window.clearTimeout(timer);
  }, [justUpdatedVersion]);

  const safeIndex = Math.max(
    0,
    Math.min(activeRevisionIndex, Math.max(0, revisions.length - 1)),
  );
  const activeRevision = revisions[safeIndex] ?? revisions[0]!;

  const srcDoc = useMemo(
    () => buildSandboxedSrcDoc(activeRevision.sanitizedHtml, report.themeMode),
    [activeRevision.sanitizedHtml, report.themeMode],
  );

  const sparseSources = useMemo(
    () => report.sources.filter((s) => s.sparseTextWarning),
    [report.sources],
  );

  const turnsRemaining = Math.max(0, report.maxTurns - report.turnCount);
  const canRefine = Boolean(onRefineReport) && turnsRemaining > 0;

  const triggerRefine = (trimmed: string) => {
    if (!trimmed || !canRefine || refining) return;
    setPendingQuestion(trimmed);
    onRefineReport?.(executionId, trimmed);
  };

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    const trimmed = instruction.trim();
    if (!trimmed) return;
    triggerRefine(trimmed);
    setInstruction("");
  };

  const handleSelectRevisionFromHistory = (index: number) => {
    setActiveRevisionIndex(index);
    previewFrameRef.current?.scrollIntoView?.({
      behavior: "smooth",
      block: "nearest",
    });
  };

  return (
    <div className="space-y-4">
      {/* Trusted Outer Chrome: Verdict, Full-Screen Studio CTA, Citations & Privacy Shield */}
      <section className="space-y-3 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-4 shadow-[var(--shadow-card)]">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0 flex-1 space-y-1">
            <div className="flex flex-wrap items-center gap-1.5">
              <Badge variant="violet">
                <Scale className="h-3 w-3" />
                {report.decisionCategory}
              </Badge>
              <Badge variant="neutral">
                {report.reportStyle === "CREATIVE"
                  ? "Creative Mode"
                  : "Basic Mode"}
              </Badge>
              {activeRevision.fallbackHtmlUsed && (
                <Badge variant="warning">Verified Fallback Card</Badge>
              )}
              {(activeRevision.modelId ?? report.modelId) && (
                <Badge variant="info">
                  <Sparkles className="h-3 w-3" />
                  {activeRevision.modelId ?? report.modelId}
                  {(activeRevision.latencyMs ?? report.latencyMs)
                    ? ` · ${activeRevision.latencyMs ?? report.latencyMs}ms`
                    : ""}
                </Badge>
              )}
            </div>
            <h3 className="text-sm font-semibold text-[var(--text-primary)]">
              {activeRevision.title}
            </h3>
            <p className="text-xs leading-relaxed text-[var(--text-secondary)]">
              {activeRevision.verdictSummary}
            </p>
          </div>

          <Button
            type="button"
            size="sm"
            variant="primary"
            onClick={() => setStudioOpen(true)}
          >
            <Maximize2 className="h-3.5 w-3.5" />
            Full-Screen Studio
          </Button>
        </div>

        {/* Verified Source Badges + Privacy Shield Summary */}
        <div className="flex flex-wrap items-center gap-1.5 border-t border-[var(--border-subtle)] pt-3">
          <span className="text-[11px] font-medium text-[var(--text-muted)]">
            Verified Sources:
          </span>
          {report.sources.map((src) => {
            const cited = activeRevision.citedSourceIds.includes(src.sourceId);
            return (
              <Badge
                key={src.sourceId}
                variant={cited ? "success" : "neutral"}
                title={`${src.appName}: ${src.title} (${src.charCount} chars)`}
              >
                <span className="font-mono">{src.sourceId}</span>
                <span>·</span>
                <span className="max-w-[160px] truncate">
                  {src.title || src.appName}
                </span>
              </Badge>
            );
          })}

          <Badge variant="success">
            <ShieldCheck className="h-3 w-3" />
            Privacy Shield ({report.totalRedactedItems} scrubbed
            {report.sanitizedElementsStripped > 0
              ? ` · ${report.sanitizedElementsStripped} HTML stripped`
              : ""}
            )
          </Badge>

          {report.droppedInvalidCitations > 0 && (
            <Badge variant="warning">
              Filtered {report.droppedInvalidCitations} invalid citation(s)
            </Badge>
          )}
        </div>

        {/* Collapsible Observation Notes & Gaps */}
        {(sparseSources.length > 0 || activeRevision.warnings.length > 0) && (
          <div className="rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] p-3 text-xs">
            <button
              type="button"
              onClick={() => setWarningsExpanded((prev) => !prev)}
              className="flex w-full items-center justify-between gap-2 text-left font-semibold text-[var(--status-warning)] cursor-pointer"
            >
              <span className="flex items-center gap-1.5">
                <AlertTriangle className="h-3.5 w-3.5" />
                Observation Notes &amp; Gaps ({activeRevision.warnings.length})
              </span>
              <ChevronDown
                className={cn(
                  "h-3.5 w-3.5 transition-transform",
                  warningsExpanded && "rotate-180",
                )}
              />
            </button>
            {warningsExpanded && (
              <ul className="mt-1.5 list-disc space-y-0.5 pl-4 text-[var(--text-secondary)]">
                {activeRevision.warnings.map((w, idx) => (
                  <li key={`${idx}-${w}`}>{w}</li>
                ))}
              </ul>
            )}
          </div>
        )}
      </section>

      {/* Locked-down Inline Sandboxed Preview Card */}
      <div
        ref={previewFrameRef}
        className="relative overflow-hidden rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] shadow-[var(--shadow-card)]"
      >
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3.5 py-2 text-[11px] text-[var(--text-muted)]">
          <div className="flex flex-wrap items-center gap-2">
            {revisions.length > 1 ? (
              <div
                role="tablist"
                aria-label="Report revisions"
                className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] p-0.5"
              >
                {revisions.map((rev, idx) => {
                  const selected = idx === safeIndex;
                  return (
                    <button
                      key={rev.revisionNumber}
                      type="button"
                      role="tab"
                      aria-selected={selected}
                      onClick={() => setActiveRevisionIndex(idx)}
                      className={cn(
                        "rounded-md px-2 py-0.5 text-[11px] font-medium transition-colors cursor-pointer",
                        selected
                          ? "bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]"
                          : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]",
                      )}
                    >
                      v{rev.revisionNumber}
                      {rev.revisionNumber === 1 ? " Initial" : ""}
                    </button>
                  );
                })}
              </div>
            ) : (
              <span className="inline-flex items-center gap-1.5">
                <Cpu className="h-3.5 w-3.5 text-[var(--status-success)]" />
                Sandboxed Pure HTML+CSS View (Zero JavaScript · Zero Network)
              </span>
            )}

            {justUpdatedVersion !== null && (
              <Badge variant="success">
                <CheckCircle2 className="h-3 w-3" />v{justUpdatedVersion} ready
              </Badge>
            )}
          </div>

          <div className="flex items-center gap-2">
            <span className="hidden font-mono sm:inline">
              {report.reportId}
            </span>
            <Button
              type="button"
              size="sm"
              variant="ghost"
              className="h-6 px-2 text-[11px]"
              onClick={() => setStudioOpen(true)}
            >
              <Maximize2 className="h-3 w-3" />
              Open Studio
            </Button>
          </div>
        </div>

        <div className="relative">
          <iframe
            sandbox=""
            title={activeRevision.title}
            srcDoc={srcDoc}
            className="h-[500px] w-full border-0"
          />

          {refining && (
            <div
              aria-live="polite"
              className="absolute inset-0 flex flex-col items-center justify-center gap-2 bg-[var(--bg-canvas)]/75 backdrop-blur-xs"
            >
              <div className="flex items-center gap-2 rounded-xl border border-[var(--accent-border)] bg-[var(--bg-surface)] px-4 py-2.5 text-xs font-medium text-[var(--text-primary)] shadow-lg">
                <Loader2 className="h-4 w-4 animate-spin text-[var(--accent-primary-hover)]" />
                Updating comparison to v{revisions.length + 1}…
              </div>
              {pendingQuestion && (
                <p className="max-w-md truncate px-4 text-[11px] text-[var(--text-secondary)]">
                  “{pendingQuestion}”
                </p>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Post-Execution Follow-Up & Collapsible Revision History */}
      {onRefineReport && (
        <section className="space-y-3 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2 text-xs font-semibold text-[var(--text-primary)]">
              <MessageSquare className="h-3.5 w-3.5 text-[var(--accent-primary-hover)]" />
              Ask a Follow-Up or Explore Revisions
            </div>
            <div className="flex items-center gap-2">
              <span className="text-[11px] text-[var(--text-muted)]">
                Turn {report.turnCount} / {report.maxTurns} (reuses captured
                sources)
              </span>
              <Button
                type="button"
                size="sm"
                variant="secondary"
                className="h-7 px-2.5 text-[11px]"
                onClick={() => setStudioOpen(true)}
              >
                <Maximize2 className="h-3 w-3" />
                Open Split Q&amp;A Studio
              </Button>
            </div>
          </div>

          {revisions.length > 1 && (
            <div className="space-y-1.5">
              {revisions.map((rev, idx) => {
                const isActive = idx === safeIndex;
                return (
                  <div
                    key={rev.revisionNumber}
                    className={cn(
                      "rounded-xl border transition-colors",
                      isActive
                        ? "border-[var(--accent-primary)] bg-[var(--bg-canvas)]"
                        : "border-[var(--border-subtle)] bg-[var(--bg-canvas)]/60 hover:border-[var(--border-strong)]",
                    )}
                  >
                    <button
                      type="button"
                      onClick={() => handleSelectRevisionFromHistory(idx)}
                      className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left cursor-pointer"
                    >
                      <div className="flex min-w-0 flex-1 items-center gap-2">
                        <Badge
                          variant={isActive ? "info" : "neutral"}
                          className="shrink-0"
                        >
                          v{rev.revisionNumber}
                        </Badge>
                        <span className="truncate text-xs font-medium text-[var(--text-primary)]">
                          {rev.prompt ? rev.prompt : "Initial Comparison"}
                        </span>
                      </div>
                      {isActive ? (
                        <Badge variant="success" className="shrink-0">
                          Viewing above
                        </Badge>
                      ) : (
                        <span className="inline-flex shrink-0 items-center gap-1 text-[11px] text-[var(--text-muted)]">
                          Switch view
                          <ChevronRight className="h-3 w-3" />
                        </span>
                      )}
                    </button>
                    {isActive && (
                      <div className="border-t border-[var(--border-subtle)] px-3 py-2 text-[11px] leading-relaxed text-[var(--text-secondary)]">
                        {rev.verdictSummary}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}

          {activeRevision.suggestions.length > 0 && canRefine && (
            <div className="flex flex-wrap gap-1.5">
              {activeRevision.suggestions.map((suggestion) => (
                <button
                  key={suggestion}
                  type="button"
                  disabled={refining}
                  onClick={() => triggerRefine(suggestion)}
                  className="rounded-full border border-[var(--border-default)] bg-[var(--bg-elevated)] px-2.5 py-1 text-[11px] text-[var(--text-secondary)] transition-colors hover:border-[var(--accent-primary)] hover:text-[var(--text-primary)] cursor-pointer disabled:opacity-50"
                >
                  {suggestion}
                </button>
              ))}
            </div>
          )}

          {refineError && (
            <div
              role="alert"
              className="rounded-lg border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3 py-2 text-xs text-[var(--text-primary)]"
            >
              {refineError}
            </div>
          )}

          <form onSubmit={handleSubmit} className="flex items-center gap-2">
            <input
              type="text"
              value={instruction}
              disabled={!canRefine || refining}
              onChange={(e) => setInstruction(e.target.value)}
              placeholder={
                turnsRemaining > 0
                  ? "Ask a follow-up (e.g., Focus only on battery life & warranty differences)..."
                  : "Maximum follow-up turns reached for this comparison."
              }
              className="h-9 flex-1 rounded-xl border border-[var(--border-default)] bg-[var(--bg-elevated)] px-3 text-xs text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] disabled:opacity-50"
            />
            <Button
              type="submit"
              size="sm"
              variant="primary"
              disabled={
                !canRefine || refining || instruction.trim().length === 0
              }
            >
              <Send className="h-3.5 w-3.5" />
              {refining ? "Updating…" : "Refine"}
            </Button>
          </form>
        </section>
      )}

      <ComparisonStudioModal
        open={studioOpen}
        onClose={() => setStudioOpen(false)}
        report={report}
        revisions={revisions}
        activeRevisionIndex={safeIndex}
        onSelectRevision={setActiveRevisionIndex}
        refining={refining}
        pendingQuestion={pendingQuestion}
        refineError={refineError}
        onSubmitRefine={onRefineReport ? triggerRefine : undefined}
      />
    </div>
  );
}
