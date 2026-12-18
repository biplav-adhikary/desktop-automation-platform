import {
  AlertTriangle,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Cpu,
  Loader2,
  MessageSquare,
  PanelRightClose,
  PanelRightOpen,
  Scale,
  Send,
  ShieldCheck,
  Sparkles,
  X,
} from "lucide-react";
import { AnimatePresence, motion } from "motion/react";
import { type FormEvent, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import type { ComparisonReport, ReportRevision } from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import { buildSandboxedSrcDoc } from "./comparisonReportUtils";

export interface ComparisonStudioModalProps {
  open: boolean;
  onClose: () => void;
  report: ComparisonReport;
  revisions: ReportRevision[];
  activeRevisionIndex: number;
  onSelectRevision: (index: number) => void;
  refining?: boolean;
  pendingQuestion?: string | null;
  refineError?: string | null;
  onSubmitRefine?: (instruction: string) => void;
}

export function ComparisonStudioModal({
  open,
  onClose,
  report,
  revisions,
  activeRevisionIndex,
  onSelectRevision,
  refining = false,
  pendingQuestion = null,
  refineError = null,
  onSubmitRefine,
}: ComparisonStudioModalProps) {
  const [railOpen, setRailOpen] = useState(true);
  const [sourcesExpanded, setSourcesExpanded] = useState(false);
  const [instruction, setInstruction] = useState("");
  const pendingCardRef = useRef<HTMLDivElement | null>(null);

  const safeIndex = Math.max(
    0,
    Math.min(activeRevisionIndex, Math.max(0, revisions.length - 1)),
  );
  const activeRevision = revisions[safeIndex] ?? revisions[0];

  const srcDoc = useMemo(
    () =>
      buildSandboxedSrcDoc(
        activeRevision?.sanitizedHtml ?? report.sanitizedHtml,
        report.themeMode,
      ),
    [activeRevision?.sanitizedHtml, report.sanitizedHtml, report.themeMode],
  );

  const turnsRemaining = Math.max(0, report.maxTurns - report.turnCount);
  const canRefine = Boolean(onSubmitRefine) && turnsRemaining > 0;

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        onClose();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  useEffect(() => {
    if (open && refining) {
      pendingCardRef.current?.scrollIntoView?.({
        behavior: "smooth",
        block: "nearest",
      });
    }
  }, [open, refining]);

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    const trimmed = instruction.trim();
    if (!trimmed || !canRefine || refining) return;
    onSubmitRefine?.(trimmed);
    setInstruction("");
  };

  const handleSuggestionClick = (suggestion: string) => {
    if (!canRefine || refining) return;
    onSubmitRefine?.(suggestion);
  };

  if (typeof document === "undefined") {
    return null;
  }

  const activeWarnings = activeRevision?.warnings ?? report.warnings;
  const activeSuggestions = activeRevision?.suggestions ?? report.suggestions;
  const activeCited = activeRevision?.citedSourceIds ?? report.citedSourceIds;

  return createPortal(
    <AnimatePresence>
      {open && (
        <motion.div
          key="comparison-studio-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.18 }}
          role="dialog"
          aria-modal="true"
          aria-label={`Comparison Studio: ${activeRevision?.title ?? report.title}`}
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-2 backdrop-blur-sm sm:p-4"
        >
          <motion.div
            key="comparison-studio-shell"
            initial={{ opacity: 0, scale: 0.98, y: 8 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.98, y: 6 }}
            transition={{ duration: 0.18, ease: "easeOut" }}
            className="flex h-full w-full flex-col overflow-hidden rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-surface)] shadow-2xl"
          >
            {/* Top Studio Toolbar */}
            <header className="flex min-h-12 shrink-0 flex-wrap items-center justify-between gap-2 border-b border-[var(--border-default)] bg-[var(--bg-canvas)] px-3.5 py-2">
              <div className="flex min-w-0 items-center gap-2">
                <Badge variant="violet" className="shrink-0">
                  <Scale className="h-3 w-3" />
                  {report.decisionCategory}
                </Badge>
                <h2 className="max-w-[260px] truncate text-xs font-semibold text-[var(--text-primary)] sm:max-w-sm">
                  {activeRevision?.title ?? report.title}
                </h2>
                <Badge
                  variant="neutral"
                  className="hidden shrink-0 sm:inline-flex"
                >
                  {report.reportStyle === "CREATIVE" ? "Creative" : "Basic"}
                </Badge>
                {report.modelId && (
                  <Badge
                    variant="info"
                    className="hidden shrink-0 md:inline-flex"
                  >
                    <Sparkles className="h-3 w-3" />
                    {report.modelId}
                  </Badge>
                )}
              </div>

              {/* Center: Revision Switcher Pills */}
              {revisions.length > 1 && (
                <div
                  role="tablist"
                  aria-label="Studio report revisions"
                  className="flex flex-wrap items-center gap-1 rounded-xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-0.5"
                >
                  {revisions.map((rev, idx) => {
                    const active = idx === safeIndex;
                    return (
                      <button
                        key={rev.revisionNumber}
                        type="button"
                        role="tab"
                        aria-selected={active}
                        onClick={() => onSelectRevision(idx)}
                        className={cn(
                          "rounded-lg px-2 py-1 text-[11px] font-medium transition-colors cursor-pointer",
                          active
                            ? "bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]"
                            : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]",
                        )}
                      >
                        v{rev.revisionNumber}
                        {rev.revisionNumber === 1 ? " · Initial" : ""}
                      </button>
                    );
                  })}
                </div>
              )}

              {/* Right: Rail Collapse + Close */}
              <div className="flex shrink-0 items-center gap-1.5">
                {onSubmitRefine && (
                  <Button
                    type="button"
                    size="sm"
                    variant="secondary"
                    onClick={() => setRailOpen((prev) => !prev)}
                  >
                    {railOpen ? (
                      <>
                        <PanelRightClose className="h-3.5 w-3.5" />
                        Hide Q&amp;A
                      </>
                    ) : (
                      <>
                        <PanelRightOpen className="h-3.5 w-3.5" />
                        Show Q&amp;A
                      </>
                    )}
                  </Button>
                )}
                <Button
                  type="button"
                  size="sm"
                  variant="ghost"
                  aria-label="Close Comparison Studio"
                  onClick={onClose}
                >
                  <X className="h-3.5 w-3.5" />
                  <span className="hidden sm:inline">Close</span>
                  <kbd className="ml-1 hidden rounded border border-[var(--border-default)] bg-[var(--bg-surface)] px-1 py-0.5 font-mono text-[10px] text-[var(--text-muted)] sm:inline">
                    Esc
                  </kbd>
                </Button>
              </div>
            </header>

            {/* Main Split Workspace */}
            <div className="flex min-h-0 flex-1 flex-col overflow-hidden md:flex-row">
              {/* Left Full-Height Sandboxed Canvas */}
              <div className="relative flex min-h-0 min-w-0 flex-1 flex-col bg-[var(--bg-surface)]">
                <div className="flex shrink-0 flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3.5 py-2 text-[11px] text-[var(--text-muted)]">
                  <div className="flex min-w-0 items-center gap-2">
                    <Badge variant="info" className="shrink-0">
                      Viewing v{activeRevision?.revisionNumber ?? 1}
                    </Badge>
                    <span className="truncate text-[var(--text-secondary)]">
                      {activeRevision?.prompt
                        ? `"${activeRevision.prompt}"`
                        : "Initial comparison output"}
                    </span>
                  </div>

                  <div className="flex items-center gap-2">
                    {revisions.length > 1 && (
                      <div className="flex items-center gap-1">
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          className="h-6 px-1.5 text-[11px]"
                          disabled={safeIndex <= 0}
                          onClick={() => onSelectRevision(safeIndex - 1)}
                        >
                          <ChevronLeft className="h-3 w-3" />
                          Prev
                        </Button>
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          className="h-6 px-1.5 text-[11px]"
                          disabled={safeIndex >= revisions.length - 1}
                          onClick={() => onSelectRevision(safeIndex + 1)}
                        >
                          Next
                          <ChevronRight className="h-3 w-3" />
                        </Button>
                      </div>
                    )}
                    <span className="hidden items-center gap-1 lg:inline-flex">
                      <Cpu className="h-3 w-3 text-[var(--status-success)]" />
                      Sandboxed Pure HTML+CSS (Zero JS)
                    </span>
                  </div>
                </div>

                <div className="relative min-h-0 flex-1">
                  <iframe
                    sandbox=""
                    title={activeRevision?.title ?? report.title}
                    srcDoc={srcDoc}
                    className="h-full min-h-0 w-full border-0"
                  />

                  {refining && (
                    <div
                      aria-live="polite"
                      className="absolute inset-0 flex flex-col items-center justify-center gap-2.5 bg-[var(--bg-canvas)]/75 backdrop-blur-xs"
                    >
                      <div className="flex items-center gap-2 rounded-xl border border-[var(--accent-border)] bg-[var(--bg-surface)] px-4 py-2.5 text-xs font-medium text-[var(--text-primary)] shadow-lg">
                        <Loader2 className="h-4 w-4 animate-spin text-[var(--accent-primary-hover)]" />
                        Synthesizing v{revisions.length + 1} from captured
                        sources…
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

              {/* Right Interactive Q&A & Collapsible Revision Thread */}
              {onSubmitRefine && railOpen && (
                <aside
                  aria-label="Follow-up Q&A and revisions"
                  className="flex min-h-0 w-full shrink-0 flex-col border-t border-[var(--border-default)] bg-[var(--bg-canvas)] md:w-[360px] md:border-l md:border-t-0 xl:w-[400px]"
                >
                  {/* Collapsible Sources & Observation Notes Drawer */}
                  <div className="shrink-0 border-b border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-2">
                    <button
                      type="button"
                      onClick={() => setSourcesExpanded((prev) => !prev)}
                      className="flex w-full items-center justify-between gap-2 text-left text-[11px] font-medium text-[var(--text-secondary)] hover:text-[var(--text-primary)] cursor-pointer"
                    >
                      <span className="flex items-center gap-1.5 truncate">
                        <ShieldCheck className="h-3.5 w-3.5 shrink-0 text-[var(--status-success)]" />
                        <span>
                          {report.sources.length} Sources · Privacy Shield (
                          {report.totalRedactedItems})
                          {activeWarnings.length > 0
                            ? ` · ${activeWarnings.length} Note(s)`
                            : ""}
                        </span>
                      </span>
                      <ChevronDown
                        className={cn(
                          "h-3.5 w-3.5 shrink-0 transition-transform",
                          sourcesExpanded && "rotate-180",
                        )}
                      />
                    </button>

                    {sourcesExpanded && (
                      <div className="mt-2.5 space-y-2 border-t border-[var(--border-subtle)] pt-2">
                        <div className="flex flex-wrap gap-1">
                          {report.sources.map((src) => {
                            const cited = activeCited.includes(src.sourceId);
                            return (
                              <Badge
                                key={src.sourceId}
                                variant={cited ? "success" : "neutral"}
                                title={`${src.appName}: ${src.title}`}
                              >
                                <span className="font-mono">
                                  {src.sourceId}
                                </span>
                                <span>·</span>
                                <span className="max-w-[130px] truncate">
                                  {src.title || src.appName}
                                </span>
                              </Badge>
                            );
                          })}
                        </div>
                        {activeWarnings.length > 0 && (
                          <div className="rounded-lg border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] p-2 text-[11px]">
                            <div className="mb-1 flex items-center gap-1 font-semibold text-[var(--status-warning)]">
                              <AlertTriangle className="h-3 w-3" />
                              Observation Notes
                            </div>
                            <ul className="list-disc space-y-0.5 pl-4 text-[var(--text-secondary)]">
                              {activeWarnings.map((w, idx) => (
                                <li key={`${idx}-${w}`}>{w}</li>
                              ))}
                            </ul>
                          </div>
                        )}
                      </div>
                    )}
                  </div>

                  {/* Scrollable Collapsible Revision Thread */}
                  <div className="dap-scroll min-h-0 flex-1 space-y-2 overflow-y-auto p-3">
                    <div className="flex items-center justify-between px-0.5 text-[11px] text-[var(--text-muted)]">
                      <span className="flex items-center gap-1.5 font-semibold text-[var(--text-primary)]">
                        <MessageSquare className="h-3.5 w-3.5 text-[var(--accent-primary-hover)]" />
                        Interactive Revisions ({revisions.length})
                      </span>
                      <span>
                        Turn {report.turnCount} / {report.maxTurns}
                      </span>
                    </div>

                    {revisions.map((rev, idx) => {
                      const isActive = idx === safeIndex;
                      return (
                        <div
                          key={rev.revisionNumber}
                          className={cn(
                            "rounded-xl border transition-colors",
                            isActive
                              ? "border-[var(--accent-primary)] bg-[var(--bg-surface)] shadow-[var(--shadow-card)]"
                              : "border-[var(--border-subtle)] bg-[var(--bg-surface)]/70 hover:border-[var(--border-strong)]",
                          )}
                        >
                          <button
                            type="button"
                            onClick={() => onSelectRevision(idx)}
                            className="flex w-full items-start justify-between gap-2 p-2.5 text-left cursor-pointer"
                          >
                            <div className="min-w-0 flex-1">
                              <div className="flex flex-wrap items-center gap-1.5">
                                <Badge
                                  variant={isActive ? "info" : "neutral"}
                                  className="shrink-0"
                                >
                                  v{rev.revisionNumber}
                                </Badge>
                                <span className="truncate text-xs font-semibold text-[var(--text-primary)]">
                                  {rev.prompt
                                    ? rev.prompt
                                    : "Initial Comparison"}
                                </span>
                              </div>
                              {!isActive && (
                                <p className="mt-1 truncate text-[11px] text-[var(--text-muted)]">
                                  {rev.verdictSummary}
                                </p>
                              )}
                            </div>
                            {isActive ? (
                              <Badge variant="success" className="shrink-0">
                                Viewing
                              </Badge>
                            ) : (
                              <ChevronRight className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                            )}
                          </button>

                          {isActive && (
                            <div className="space-y-2 border-t border-[var(--border-subtle)] px-2.5 pb-2.5 pt-2 text-xs">
                              <p className="leading-relaxed text-[var(--text-secondary)]">
                                {rev.verdictSummary}
                              </p>
                              <div className="flex flex-wrap items-center gap-1">
                                {rev.citedSourceIds.map((srcId) => (
                                  <Badge key={srcId} variant="success">
                                    {srcId}
                                  </Badge>
                                ))}
                                {rev.fallbackHtmlUsed && (
                                  <Badge variant="warning">Fallback Card</Badge>
                                )}
                              </div>
                            </div>
                          )}
                        </div>
                      );
                    })}

                    {refining && (
                      <div
                        ref={pendingCardRef}
                        className="rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] p-2.5 text-xs"
                      >
                        <div className="flex items-center gap-2 font-medium text-[var(--text-primary)]">
                          <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent-primary-hover)]" />
                          <span>Building v{revisions.length + 1}…</span>
                        </div>
                        {pendingQuestion && (
                          <p className="mt-1 text-[11px] text-[var(--text-secondary)]">
                            {pendingQuestion}
                          </p>
                        )}
                      </div>
                    )}
                  </div>

                  {/* Pinned Composer */}
                  <div className="shrink-0 space-y-2.5 border-t border-[var(--border-default)] bg-[var(--bg-surface)] p-3">
                    {activeSuggestions.length > 0 && canRefine && (
                      <div className="flex flex-wrap gap-1.5">
                        {activeSuggestions.map((suggestion) => (
                          <button
                            key={suggestion}
                            type="button"
                            disabled={refining}
                            onClick={() => handleSuggestionClick(suggestion)}
                            className="rounded-full border border-[var(--border-default)] bg-[var(--bg-elevated)] px-2.5 py-1 text-left text-[11px] text-[var(--text-secondary)] transition-colors hover:border-[var(--accent-primary)] hover:text-[var(--text-primary)] cursor-pointer disabled:opacity-50"
                          >
                            {suggestion}
                          </button>
                        ))}
                      </div>
                    )}

                    {refineError && (
                      <div
                        role="alert"
                        className="rounded-lg border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-2.5 py-2 text-[11px] text-[var(--text-primary)]"
                      >
                        {refineError}
                      </div>
                    )}

                    <form
                      onSubmit={handleSubmit}
                      className="flex items-center gap-2"
                    >
                      <input
                        type="text"
                        value={instruction}
                        disabled={!canRefine || refining}
                        onChange={(e) => setInstruction(e.target.value)}
                        placeholder={
                          turnsRemaining > 0
                            ? "Ask follow-up to generate next view…"
                            : "Maximum follow-up turns reached."
                        }
                        className="h-9 min-w-0 flex-1 rounded-xl border border-[var(--border-default)] bg-[var(--bg-elevated)] px-3 text-xs text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] disabled:opacity-50"
                      />
                      <Button
                        type="submit"
                        size="sm"
                        variant="primary"
                        disabled={
                          !canRefine ||
                          refining ||
                          instruction.trim().length === 0
                        }
                      >
                        <Send className="h-3.5 w-3.5" />
                        {refining ? "…" : "Ask"}
                      </Button>
                    </form>
                    <div className="text-[10px] text-[var(--text-muted)]">
                      {turnsRemaining} of {report.maxTurns} follow-up turns left
                      · Reuses captured sources without re-reading windows
                    </div>
                  </div>
                </aside>
              )}
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>,
    document.body,
  );
}
