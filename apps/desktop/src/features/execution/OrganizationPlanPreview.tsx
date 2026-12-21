import {
  AlertTriangle,
  ArrowRight,
  ChevronDown,
  ChevronRight,
  EyeOff,
  Folder,
  Info,
  ShieldCheck,
} from "lucide-react";
import { useMemo, useState } from "react";
import type {
  ApprovalDecisionPayload,
  OrganizationPlan,
  PlannedFileOperation,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Collapsible,
  CollapsibleContent,
  CollapsibleTrigger,
} from "@/components/ui/collapsible";
import {
  Tooltip,
  TooltipContent,
  TooltipTrigger,
} from "@/components/ui/tooltip";
import { cn } from "@/lib/cn";
import { formatBytes, formatOptionLabel } from "@/lib/format";

const AVAILABLE_CATEGORIES = [
  "Govt & Official",
  "Finance",
  "Work",
  "Personal",
  "Private",
  "Screenshots",
  "Installers",
  "Documents",
  "Images",
  "Archives",
  "Audio",
  "Video",
  "Code & Data",
  "_Duplicates",
  "_NeedsReview",
];

export interface OrganizationPlanPreviewProps {
  plan: OrganizationPlan;
  changedOpIds?: string[];
  submitting?: boolean;
  readOnly?: boolean;
  onApprove?: (payload: ApprovalDecisionPayload) => void | Promise<void>;
  onReject?: () => void | Promise<void>;
}

/**
 * Reusable interactive plan preview for deterministic and hybrid AI
 * organization workflows. Ephemeral per-file draft selections stay local in useState.
 */
export function OrganizationPlanPreview({
  plan,
  changedOpIds = [],
  submitting = false,
  readOnly = false,
  onApprove,
  onReject,
}: OrganizationPlanPreviewProps) {
  const [excludedOpIds, setExcludedOpIds] = useState<Set<string>>(new Set());
  const [categoryOverrides, setCategoryOverrides] = useState<
    Record<string, string>
  >({});
  const [keepOriginalNameIds, setKeepOriginalNameIds] = useState<Set<string>>(
    new Set(),
  );
  // Zero-friction default: collapsed unless the user explicitly expands it.
  const [showLowConfidenceReview, setShowLowConfidenceReview] =
    useState<boolean>(false);
  const [showIgnoredFiles, setShowIgnoredFiles] = useState<boolean>(true);
  const [showOtherSkipped, setShowOtherSkipped] = useState<boolean>(false);
  const [showAllWarnings, setShowAllWarnings] = useState<boolean>(false);
  const [openFolders, setOpenFolders] = useState<Record<string, boolean>>({});

  const changedSet = useMemo(() => new Set(changedOpIds), [changedOpIds]);

  const folderOptions = useMemo(() => {
    const unique = new Set<string>();
    for (const node of plan.proposedTree) {
      if (node.category) unique.add(node.category);
    }
    for (const cat of AVAILABLE_CATEGORIES) {
      unique.add(cat);
    }
    return Array.from(unique);
  }, [plan.proposedTree]);

  const ignoredItems = useMemo(
    () =>
      plan.skipped.filter((item) => item.reasonCode === "IGNORED_BY_PATTERN"),
    [plan.skipped],
  );
  const otherSkippedItems = useMemo(
    () =>
      plan.skipped.filter((item) => item.reasonCode !== "IGNORED_BY_PATTERN"),
    [plan.skipped],
  );
  const readErrorSkippedCount = useMemo(
    () =>
      otherSkippedItems.filter((item) => item.reasonCode === "FILE_READ_ERROR")
        .length,
    [otherSkippedItems],
  );
  const activeDownloadSkippedCount = useMemo(
    () =>
      otherSkippedItems.filter((item) => item.reasonCode === "ACTIVE_DOWNLOAD")
        .length,
    [otherSkippedItems],
  );
  const extractionWarningCount = useMemo(
    () =>
      plan.warnings.filter((w) => w.code === "TEXT_EXTRACTION_SKIPPED").length,
    [plan.warnings],
  );
  const redactedForAiCount = plan.summary.redactedForAiCount ?? 0;

  const toggleKeepOriginalName = (opId: string) => {
    setKeepOriginalNameIds((prev) => {
      const next = new Set(prev);
      if (next.has(opId)) next.delete(opId);
      else next.add(opId);
      return next;
    });
  };

  const opsById = useMemo(() => {
    const map = new Map<string, PlannedFileOperation>();
    for (const op of plan.operations) {
      map.set(op.opId, op);
    }
    return map;
  }, [plan.operations]);

  const toggleExcluded = (opId: string) => {
    setExcludedOpIds((prev) => {
      const next = new Set(prev);
      if (next.has(opId)) next.delete(opId);
      else next.add(opId);
      return next;
    });
  };

  const updateCategory = (opId: string, category: string) => {
    setCategoryOverrides((prev) => {
      const next = { ...prev };
      if (!category || category === "__DEFAULT__") {
        delete next[opId];
      } else {
        next[opId] = category;
      }
      return next;
    });
  };

  const toggleFolder = (folderPath: string) => {
    setOpenFolders((prev) => ({
      ...prev,
      [folderPath]: !(prev[folderPath] ?? true),
    }));
  };

  const handleApprove = () => {
    if (!onApprove) return;
    const renameOverrides: Record<string, string> = {};
    for (const opId of keepOriginalNameIds) {
      renameOverrides[opId] = "__KEEP_ORIGINAL__";
    }
    void onApprove({
      decision: "APPROVE",
      overrides: {
        excludedOpIds: Array.from(excludedOpIds),
        categoryOverrides,
        ...(Object.keys(renameOverrides).length > 0 ? { renameOverrides } : {}),
      },
    });
  };

  const lowConfidence = plan.lowConfidenceItems ?? [];
  const totalMovable = plan.operations.filter(
    (op) => op.action !== "SKIP",
  ).length;
  const activeMoves = Math.max(
    0,
    totalMovable -
      Array.from(excludedOpIds).filter(
        (id) => opsById.get(id)?.action !== "SKIP",
      ).length +
      Object.keys(categoryOverrides).filter(
        (id) => opsById.get(id)?.action === "SKIP",
      ).length,
  );
  const excludedCount = excludedOpIds.size;

  return (
    <section
      aria-label="Proposed organization plan"
      className="space-y-4 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)]"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="text-[15px] font-semibold text-[var(--text-primary)]">
            Proposed Organization Plan
          </h2>
          <p className="mt-0.5 font-mono text-xs text-[var(--text-muted)]">
            {plan.rootDirectory}
          </p>
        </div>
        <Badge variant={readOnly ? "info" : "warning"}>
          {readOnly
            ? "Dry Run · No files modified"
            : "Preview · No files moved yet"}
        </Badge>
      </div>

      {/* 4-Column Metric Strip */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            Files Analyzed
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--text-primary)]">
            {plan.summary.regularFilesAnalyzed ??
              plan.summary.totalFilesAnalyzed ??
              plan.operations.length}
          </div>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            Planned Moves
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--accent-primary-hover)]">
            {activeMoves}
            {(plan.summary.renamedCount ?? 0) > 0 && (
              <span className="ml-1.5 text-xs font-normal text-[var(--text-muted)]">
                ({plan.summary.renamedCount} renamed)
              </span>
            )}
          </div>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            Exact Duplicates
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--status-warning)]">
            {plan.summary.duplicatesDetected ??
              plan.summary.duplicateCount ??
              0}
            {(plan.summary.reclaimableDuplicateBytes ??
              plan.summary.duplicateBytesReclaimable ??
              0) > 0 && (
              <span className="ml-1.5 text-xs font-normal text-[var(--text-muted)]">
                (
                {formatBytes(
                  plan.summary.reclaimableDuplicateBytes ??
                    plan.summary.duplicateBytesReclaimable,
                )}
                )
              </span>
            )}
          </div>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            {plan.summary.plannerMode === "AI_POWERED"
              ? "Ignored / Shielded"
              : "Low Confidence"}
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--text-primary)]">
            {plan.summary.plannerMode === "AI_POWERED" ? (
              <>
                {ignoredItems.length}
                <span className="ml-1.5 text-xs font-normal text-[var(--text-muted)]">
                  · {redactedForAiCount} shielded
                </span>
              </>
            ) : (
              <>
                {lowConfidence.length}
                <span className="ml-1.5 text-xs font-normal text-[var(--text-muted)]">
                  optional
                </span>
              </>
            )}
          </div>
        </div>
      </div>

      {/* Privacy Shield Summary Banner */}
      {(redactedForAiCount > 0 || ignoredItems.length > 0) && (
        <div className="flex flex-wrap items-center gap-2 rounded-xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]">
          <ShieldCheck className="h-4 w-4 shrink-0 text-[var(--status-success)]" />
          <span>
            <strong className="text-[var(--status-success)]">
              Privacy Shield Active:
            </strong>{" "}
            {redactedForAiCount > 0 && (
              <>
                {redactedForAiCount} source-code or sensitive key/ID file(s)
                were anonymized before AI and mapped back locally.{" "}
              </>
            )}
            {ignoredItems.length > 0 && (
              <>
                {ignoredItems.length} ignored file(s) excluded from AI and file
                moves.
              </>
            )}
          </span>
        </div>
      )}

      {/* Ignored Files Review Panel (shown before organizing) */}
      {ignoredItems.length > 0 && (
        <Collapsible
          open={showIgnoredFiles}
          onOpenChange={setShowIgnoredFiles}
          className="overflow-hidden rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)]"
        >
          <CollapsibleTrigger asChild>
            <button
              type="button"
              className="flex w-full items-center justify-between gap-2 px-3.5 py-2.5 text-left text-xs transition-colors hover:bg-[var(--bg-surface-hover)] cursor-pointer"
            >
              <span className="flex items-center gap-2 font-semibold text-[var(--text-primary)]">
                <EyeOff className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                <span>
                  Ignored Files ({ignoredItems.length}) — Excluded from AI &amp;
                  Moves
                </span>
              </span>
              <ChevronDown
                className={cn(
                  "h-3.5 w-3.5 text-[var(--text-muted)] transition-transform",
                  showIgnoredFiles && "rotate-180",
                )}
              />
            </button>
          </CollapsibleTrigger>
          <CollapsibleContent className="divide-y divide-[var(--border-subtle)] border-t border-[var(--border-subtle)] bg-[var(--bg-surface)]">
            {ignoredItems.map((item, idx) => (
              <div
                key={`${item.path ?? item.fileName ?? "ignored"}-${idx}`}
                className="flex flex-wrap items-center justify-between gap-2 px-3.5 py-2 text-xs"
              >
                <span className="truncate font-mono text-[var(--text-primary)]">
                  {item.relativePath ?? item.fileName ?? item.path}
                </span>
                <Badge variant="neutral">
                  Pattern: {item.matchedPattern ?? "ignore"}
                </Badge>
              </div>
            ))}
          </CollapsibleContent>
        </Collapsible>
      )}

      {/* Zero-Friction Collapsed Low-Confidence Review Drawer */}
      {lowConfidence.length > 0 && (
        <Collapsible
          open={showLowConfidenceReview}
          onOpenChange={setShowLowConfidenceReview}
          className="overflow-hidden rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)]"
        >
          <div className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
            <div className="text-xs">
              <strong className="text-[var(--status-warning)]">
                {lowConfidence.length} low-confidence file(s)
              </strong>
              <span className="text-[var(--text-secondary)]">
                {" "}
                · Default:{" "}
                <strong className="text-[var(--text-primary)]">
                  {formatOptionLabel(plan.defaultLowConfidenceAction)}
                </strong>{" "}
                — apply right away or review optionally.
              </span>
            </div>

            <CollapsibleTrigger asChild>
              <Button type="button" size="sm" variant="secondary">
                {showLowConfidenceReview
                  ? "Hide Low-Confidence Review"
                  : `Review ${lowConfidence.length} Low-Confidence File(s) (Optional)`}
                <ChevronDown
                  className={cn(
                    "h-3.5 w-3.5 transition-transform",
                    showLowConfidenceReview && "rotate-180",
                  )}
                />
              </Button>
            </CollapsibleTrigger>
          </div>

          <CollapsibleContent className="space-y-2 border-t border-[var(--status-warning-border)] px-4 pb-3.5 pt-3">
            {lowConfidence.map((op) => (
              <div
                key={op.opId}
                className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-3 py-2 text-xs shadow-[var(--shadow-control)]"
              >
                <div className="min-w-0 flex-1">
                  <div className="truncate font-mono font-medium text-[var(--text-primary)]">
                    {op.fileName}
                  </div>
                  <div className="truncate text-[11px] text-[var(--text-muted)]">
                    {op.reason}
                  </div>
                </div>
                {!readOnly && (
                  <select
                    aria-label={`Category for ${op.fileName}`}
                    value={categoryOverrides[op.opId] ?? "__DEFAULT__"}
                    onChange={(event) =>
                      updateCategory(op.opId, event.target.value)
                    }
                    className="h-8 rounded-lg border border-[var(--border-default)] bg-[var(--bg-input)] px-2.5 text-xs text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-colors hover:border-[var(--border-strong)] focus-visible:border-[var(--accent-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-soft)]"
                  >
                    <option value="__DEFAULT__">
                      Use default (
                      {formatOptionLabel(plan.defaultLowConfidenceAction)})
                    </option>
                    {folderOptions.map((category) => (
                      <option key={category} value={category}>
                        Move to /{category}
                      </option>
                    ))}
                  </select>
                )}
              </div>
            ))}
          </CollapsibleContent>
        </Collapsible>
      )}

      {/* Proposed Folder Tree */}
      <div className="space-y-2.5">
        <div className="text-xs font-semibold text-[var(--text-secondary)]">
          Proposed Folder Structure
        </div>

        {plan.proposedTree.length === 0 ? (
          <p className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-4 py-6 text-center text-xs text-[var(--text-muted)]">
            No files require moving based on the current rules.
          </p>
        ) : (
          plan.proposedTree.map((node) => {
            const isOpen = openFolders[node.folderPath] ?? true;
            return (
              <Collapsible
                key={node.folderPath}
                open={isOpen}
                onOpenChange={() => toggleFolder(node.folderPath)}
                className="overflow-hidden rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)]"
              >
                <CollapsibleTrigger asChild>
                  <button
                    type="button"
                    className="flex w-full items-center justify-between gap-2 px-3.5 py-2.5 text-left text-xs transition-colors hover:bg-[var(--bg-surface-hover)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--accent-primary)] cursor-pointer"
                  >
                    <div className="min-w-0 flex-1">
                      <span className="flex items-center gap-2 font-semibold text-[var(--text-primary)]">
                        {isOpen ? (
                          <ChevronDown className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                        ) : (
                          <ChevronRight className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                        )}
                        <Folder className="h-3.5 w-3.5 shrink-0 text-[var(--accent-primary-hover)]" />
                        <span className="truncate">
                          /{node.category.split("/").join(" / ")}
                        </span>
                      </span>
                      {node.description && (
                        <p className="mt-0.5 pl-9 text-[11px] font-normal text-[var(--text-muted)]">
                          {node.description}
                        </p>
                      )}
                    </div>
                    <span className="tabular-nums text-[var(--text-muted)]">
                      {node.fileCount} file(s) · {formatBytes(node.totalBytes)}
                    </span>
                  </button>
                </CollapsibleTrigger>

                <CollapsibleContent className="divide-y divide-[var(--border-subtle)] border-t border-[var(--border-subtle)] bg-[var(--bg-surface)]">
                  {node.opIds.map((opId) => {
                    const op = opsById.get(opId);
                    if (!op) return null;
                    const excluded = excludedOpIds.has(op.opId);
                    const overriddenCat = categoryOverrides[op.opId];
                    const hasSuggestedRename =
                      Boolean(op.targetFileName) &&
                      op.targetFileName !== op.fileName;
                    const keepingOriginalName = keepOriginalNameIds.has(
                      op.opId,
                    );
                    const wasUpdatedInRefinement = changedSet.has(op.opId);

                    return (
                      <div
                        key={op.opId}
                        className={cn(
                          "flex flex-wrap items-center justify-between gap-3 px-3.5 py-2.5 text-xs transition-opacity",
                          excluded && "opacity-45",
                          wasUpdatedInRefinement &&
                            "bg-[var(--status-violet-soft)]/50",
                        )}
                      >
                        <div className="flex min-w-0 flex-1 items-start gap-2.5">
                          {!readOnly && (
                            <input
                              type="checkbox"
                              aria-label={`Include ${op.fileName}`}
                              checked={!excluded}
                              onChange={() => toggleExcluded(op.opId)}
                              className="mt-0.5 h-3.5 w-3.5 rounded accent-[var(--accent-primary)] cursor-pointer"
                            />
                          )}
                          <div className="min-w-0 flex-1">
                            <div className="flex flex-wrap items-center gap-2">
                              <span
                                className={cn(
                                  "truncate font-mono font-medium text-[var(--text-primary)]",
                                  excluded && "line-through",
                                )}
                              >
                                {op.fileName}
                              </span>
                              {hasSuggestedRename && !keepingOriginalName && (
                                <span className="inline-flex items-center gap-1 rounded-md border border-[var(--status-violet-border)] bg-[var(--status-violet-soft)] px-1.5 py-0.5 font-mono text-[11px] font-medium text-[var(--status-violet)]">
                                  <ArrowRight className="h-3 w-3" />
                                  {op.targetFileName}
                                </span>
                              )}
                              {hasSuggestedRename && !readOnly && (
                                <button
                                  type="button"
                                  onClick={() =>
                                    toggleKeepOriginalName(op.opId)
                                  }
                                  className="text-[11px] font-medium text-[var(--text-muted)] underline-offset-2 hover:text-[var(--text-primary)] hover:underline cursor-pointer"
                                >
                                  {keepingOriginalName
                                    ? "Use AI name"
                                    : "Keep original"}
                                </button>
                              )}
                              {op.redactedForAi && (
                                <Badge variant="success">
                                  <ShieldCheck className="h-3 w-3" />
                                  Shielded
                                </Badge>
                              )}
                              {wasUpdatedInRefinement && (
                                <Badge variant="violet">Updated</Badge>
                              )}
                              {op.action === "QUARANTINE_DUPLICATE" && (
                                <Badge variant="warning">Duplicate</Badge>
                              )}
                              <Badge
                                variant={
                                  op.confidence === "HIGH"
                                    ? "success"
                                    : op.confidence === "MEDIUM"
                                      ? "info"
                                      : "warning"
                                }
                              >
                                {op.confidence}
                              </Badge>
                            </div>

                            {op.tags.length > 0 && (
                              <div className="mt-1.5 flex flex-wrap gap-1">
                                {op.tags.slice(0, 4).map((tag, tagIdx) => {
                                  const label = tag.tag ?? tag.name ?? "";
                                  if (!label) return null;
                                  return (
                                    <Tooltip
                                      key={`${op.opId}-${label}-${tag.source}-${tagIdx}`}
                                    >
                                      <TooltipTrigger asChild>
                                        <span className="inline-flex cursor-help items-center rounded-md border border-[var(--border-default)] bg-[var(--bg-canvas)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--text-secondary)]">
                                          {label}
                                        </span>
                                      </TooltipTrigger>
                                      <TooltipContent>
                                        <span className="font-mono text-[11px] text-[var(--text-muted)]">
                                          {tag.source}:
                                        </span>{" "}
                                        {tag.detail ??
                                          `score ${tag.score ?? tag.confidence ?? ""}`}
                                      </TooltipContent>
                                    </Tooltip>
                                  );
                                })}
                              </div>
                            )}
                          </div>
                        </div>

                        <div className="flex items-center gap-2.5">
                          <span className="tabular-nums text-[11px] text-[var(--text-muted)]">
                            {formatBytes(op.sizeBytes)}
                          </span>
                          {!readOnly && (
                            <select
                              aria-label={`Override category for ${op.fileName}`}
                              disabled={excluded}
                              value={overriddenCat ?? op.assignedCategory}
                              onChange={(event) =>
                                updateCategory(
                                  op.opId,
                                  event.target.value === op.assignedCategory
                                    ? "__DEFAULT__"
                                    : event.target.value,
                                )
                              }
                              className="h-7 rounded-md border border-[var(--border-default)] bg-[var(--bg-input)] px-2 text-[11px] text-[var(--text-primary)] shadow-[var(--shadow-control)] transition-colors hover:border-[var(--border-strong)] focus-visible:border-[var(--accent-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-soft)] disabled:opacity-50"
                            >
                              {folderOptions.map((category) => (
                                <option key={category} value={category}>
                                  {category}
                                </option>
                              ))}
                              <option value="LEAVE_IN_PLACE">
                                Leave in place
                              </option>
                            </select>
                          )}
                        </div>
                      </div>
                    );
                  })}
                </CollapsibleContent>
              </Collapsible>
            );
          })
        )}
      </div>

      {/* Skipped Items (unreadable files, active downloads) & Content Warnings */}
      {otherSkippedItems.length > 0 && (
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] text-xs text-[var(--text-secondary)]">
          <button
            type="button"
            onClick={() => setShowOtherSkipped((prev) => !prev)}
            className="flex w-full items-center justify-between gap-2 px-3.5 py-2.5 text-left transition-colors hover:bg-[var(--bg-surface-hover)] cursor-pointer"
          >
            <span className="flex items-center gap-2">
              <Info className="h-4 w-4 shrink-0 text-[var(--status-info)]" />
              <span>
                {readErrorSkippedCount > 0 && activeDownloadSkippedCount > 0
                  ? `${readErrorSkippedCount} file(s) skipped due to read/access errors · ${activeDownloadSkippedCount} active download(s) skipped.`
                  : readErrorSkippedCount > 0
                    ? `${readErrorSkippedCount} file(s) skipped due to read or access errors.`
                    : `${otherSkippedItems.length} file(s) skipped safely (such as active browser downloads).`}
              </span>
            </span>
            {showOtherSkipped ? (
              <ChevronDown className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
            ) : (
              <ChevronRight className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
            )}
          </button>
          {showOtherSkipped && (
            <ul className="space-y-1 border-t border-[var(--border-subtle)] px-4 py-2.5">
              {otherSkippedItems.map((item, idx) => (
                <li
                  key={`${item.path ?? item.fileName ?? "skip"}-${idx}`}
                  className="flex flex-wrap items-baseline justify-between gap-2 text-[11px]"
                >
                  <span className="font-mono text-[var(--text-primary)]">
                    {item.fileName ?? item.path ?? "Unnamed file"}
                  </span>
                  <span className="text-[var(--text-muted)]">
                    {item.reasonText ?? "Skipped safely."}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {plan.warnings.length > 0 && (
        <div className="space-y-1.5 rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] px-3.5 py-3 text-xs">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-1.5 font-semibold text-[var(--status-warning)]">
              <AlertTriangle className="h-3.5 w-3.5" />
              {extractionWarningCount > 0
                ? `${extractionWarningCount} file(s) skipped deep text extraction (${plan.warnings.length} total warning(s))`
                : `Warnings (${plan.warnings.length})`}
            </div>
            {plan.warnings.length > 5 && (
              <button
                type="button"
                onClick={() => setShowAllWarnings((prev) => !prev)}
                className="text-[11px] font-medium text-[var(--status-warning)] underline-offset-2 hover:underline cursor-pointer"
              >
                {showAllWarnings
                  ? "Show fewer"
                  : `Show all ${plan.warnings.length}`}
              </button>
            )}
          </div>
          <ul className="space-y-1 pl-5 text-[var(--text-secondary)] list-disc">
            {(showAllWarnings ? plan.warnings : plan.warnings.slice(0, 5)).map(
              (warning, idx) => (
                <li
                  key={`${warning.path ?? warning.fileName ?? "warn"}-${idx}`}
                >
                  {warning.message}
                </li>
              ),
            )}
          </ul>
        </div>
      )}

      {/* Sticky Approval Action Bar (omitted in Dry-Run read-only preview) */}
      {!readOnly && (
        <div className="sticky bottom-3 z-10 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-elevated)]/95 px-4 py-3 shadow-[var(--shadow-elevated)] backdrop-blur-md">
          <div className="text-xs font-medium tabular-nums text-[var(--text-secondary)]">
            Applying{" "}
            <strong className="text-[var(--text-primary)]">
              {activeMoves}
            </strong>{" "}
            move(s)
            {excludedCount > 0 ? ` · ${excludedCount} excluded` : ""} · Rollback
            journal enabled
          </div>
          <div className="flex items-center gap-2">
            <Button
              type="button"
              variant="secondary"
              disabled={submitting}
              onClick={() => void onReject?.()}
            >
              Cancel Plan
            </Button>
            <Button
              type="button"
              variant="primary"
              disabled={submitting}
              onClick={handleApprove}
            >
              {submitting ? "Applying…" : "Apply Changes"}
            </Button>
          </div>
        </div>
      )}
    </section>
  );
}
