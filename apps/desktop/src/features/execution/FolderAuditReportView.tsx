import {
  AlertTriangle,
  ArrowRight,
  Check,
  ChevronDown,
  ChevronRight,
  Clock,
  Copy,
  Files,
  FileText,
  Folder,
  FolderOpen,
  HardDrive,
  Info,
  Layers,
  Search,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Trash2,
} from "lucide-react";
import { motion } from "motion/react";
import { useMemo, useState } from "react";
import {
  type AiAuditBrief,
  type FolderAuditReport,
  revealInFileManager,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn } from "@/lib/cn";
import { formatBytes } from "@/lib/format";
import { getPlatformInfo } from "@/lib/platform";

export interface FolderAuditEntry {
  name: string;
  path: string;
  isDir: boolean;
  sizeBytes: number;
}

export interface FolderAuditReportViewProps {
  executionId: string;
  rootDirectory: string;
  report?: FolderAuditReport | null;
  aiBrief?: AiAuditBrief | null;
  legacyEntries?: FolderAuditEntry[] | null;
  platformHint?: string | null;
  onHandoffWorkflow?: (
    workflowId: string,
    prefillInputs?: Record<string, unknown>,
  ) => void;
}

type AuditTab = "overview" | "storage" | "alerts" | "files";
type FileFilter = "ALL" | "ALERTS" | "DUPLICATES";

const CATEGORY_PALETTE = [
  "bg-[var(--accent-primary)]",
  "bg-[var(--status-violet)]",
  "bg-[var(--status-info)]",
  "bg-[var(--status-success)]",
  "bg-[var(--status-warning)]",
  "bg-[var(--status-danger)]",
];

function gradeMeta(grade: string): {
  label: string;
  variant: "success" | "warning" | "danger" | "info";
  strokeColor: string;
  textColor: string;
} {
  switch (grade) {
    case "HEALTHY":
      return {
        label: "Healthy",
        variant: "success",
        strokeColor: "var(--status-success)",
        textColor: "text-[var(--status-success)]",
      };
    case "NEEDS_CLEANUP":
      return {
        label: "Needs Cleanup",
        variant: "warning",
        strokeColor: "var(--status-warning)",
        textColor: "text-[var(--status-warning)]",
      };
    case "CLUTTERED":
      return {
        label: "Cluttered",
        variant: "warning",
        strokeColor: "var(--status-warning)",
        textColor: "text-[var(--status-warning)]",
      };
    default:
      return {
        label: "High Waste",
        variant: "danger",
        strokeColor: "var(--status-danger)",
        textColor: "text-[var(--status-danger)]",
      };
  }
}

function severityBadgeVariant(
  severity: string,
): "danger" | "warning" | "info" | "neutral" {
  switch (severity) {
    case "HIGH":
      return "danger";
    case "MEDIUM":
      return "warning";
    case "INFO":
      return "info";
    default:
      return "neutral";
  }
}

function formatAgeDays(days: number): string {
  if (days <= 0) return "Today";
  if (days === 1) return "1d ago";
  if (days < 30) return `${days}d ago`;
  if (days < 365) return `${Math.round(days / 30)}mo ago`;
  return `${(days / 365).toFixed(1)}y ago`;
}

function workflowButtonLabel(workflowId: string): string {
  switch (workflowId) {
    case "workspace-organizer":
      return "Organize This Folder";
    case "ai-folder-organizer":
      return "AI Organize Folder";
    case "document-finder":
      return "Search Inside Folder";
    default:
      return "Open Workflow";
  }
}

function baseNameOf(fullPath: string): string {
  const parts = fullPath.split(/[\\/]/);
  return parts[parts.length - 1] || fullPath;
}

export function buildAuditMarkdownReport(
  report: FolderAuditReport,
  aiBrief?: AiAuditBrief | null,
): string {
  const lines: string[] = [];
  lines.push(`# Folder Audit Report`);
  lines.push(`- **Folder:** \`${report.rootDirectory}\``);
  lines.push(`- **Scanned:** ${report.scannedAt}`);
  lines.push(
    `- **Health Score:** **${report.health.score}/100** (${gradeMeta(report.health.grade).label})`,
  );
  lines.push(`- **Verdict:** ${report.health.headline}`);
  lines.push("");
  lines.push("## Summary");
  lines.push(
    `- **Files:** ${report.summary.regularFiles} (${report.summary.subfolders} subfolders)`,
  );
  lines.push(`- **Total Size:** ${formatBytes(report.summary.totalBytes)}`);
  lines.push(
    `- **Reclaimable Space:** ${formatBytes(report.summary.reclaimableBytes)} (${report.summary.duplicateFilesCount} exact duplicates, ${formatBytes(report.summary.duplicateWastedBytes)})`,
  );
  lines.push(
    `- **Stale Files (>${report.staleThresholdDays}d):** ${report.summary.staleFilesCount} (${formatBytes(report.summary.staleBytes)})`,
  );
  lines.push(
    `- **Hygiene Alerts:** ${report.summary.hygieneAlertsCount} (${report.summary.highSeverityAlertsCount} high severity)`,
  );

  if (aiBrief?.generated) {
    lines.push("");
    lines.push(
      `## AI Executive Brief (${aiBrief.providerId} · ${aiBrief.modelId})`,
    );
    lines.push(aiBrief.executiveSummary);
    if (aiBrief.workspaceThemes.length > 0) {
      lines.push(`- **Themes:** ${aiBrief.workspaceThemes.join(", ")}`);
    }
    if (aiBrief.suggestedFolderStrategy) {
      lines.push(
        `- **Suggested Strategy:** ${aiBrief.suggestedFolderStrategy}`,
      );
    }
    if (aiBrief.cleanupRecommendations.length > 0) {
      lines.push("### AI Cleanup Recommendations");
      for (const rec of aiBrief.cleanupRecommendations) {
        lines.push(`- ${rec}`);
      }
    }
  }

  if (report.findings.length > 0) {
    lines.push("");
    lines.push("## Hygiene & Privacy Findings");
    for (const f of report.findings) {
      lines.push(`- **[${f.severity}] ${f.title}:** ${f.detail}`);
    }
  }

  if (report.categoryBreakdown.length > 0) {
    lines.push("");
    lines.push("## Storage by Category");
    for (const c of report.categoryBreakdown) {
      lines.push(
        `- **${c.category}:** ${c.fileCount} files · ${formatBytes(c.totalBytes)} (${c.percentOfBytes}%)`,
      );
    }
  }

  if (report.largestFiles.length > 0) {
    lines.push("");
    lines.push("## Largest Files");
    for (const lf of report.largestFiles.slice(0, 5)) {
      lines.push(
        `- \`${lf.relativePath}\` — ${formatBytes(lf.sizeBytes)} (${lf.percentOfBytes}%, ${lf.category})`,
      );
    }
  }

  return lines.join("\n");
}

function HealthScoreGauge({ score, grade }: { score: number; grade: string }) {
  const clamped = Math.max(0, Math.min(100, score));
  const radius = 34;
  const circumference = 2 * Math.PI * radius;
  const dashOffset = circumference * (1 - clamped / 100);
  const meta = gradeMeta(grade);

  return (
    <div
      className="relative flex h-24 w-24 shrink-0 items-center justify-center"
      aria-label={`Workspace health score ${clamped} out of 100`}
    >
      <svg className="h-24 w-24 -rotate-90" viewBox="0 0 84 84">
        <circle
          cx="42"
          cy="42"
          r={radius}
          fill="none"
          stroke="var(--border-default)"
          strokeWidth="7"
        />
        <motion.circle
          cx="42"
          cy="42"
          r={radius}
          fill="none"
          stroke={meta.strokeColor}
          strokeWidth="7"
          strokeLinecap="round"
          strokeDasharray={circumference}
          initial={{ strokeDashoffset: circumference }}
          animate={{ strokeDashoffset: dashOffset }}
          transition={{ duration: 0.65, ease: [0.22, 1, 0.36, 1] }}
        />
      </svg>
      <div className="absolute inset-0 flex flex-col items-center justify-center">
        <span
          className={cn(
            "text-2xl font-bold leading-none tabular-nums",
            meta.textColor,
          )}
        >
          {clamped}
        </span>
        <span className="mt-1 text-[10px] font-medium text-[var(--text-muted)]">
          / 100
        </span>
      </div>
    </div>
  );
}

export function FolderAuditReportView({
  executionId,
  rootDirectory,
  report,
  aiBrief,
  legacyEntries,
  platformHint,
  onHandoffWorkflow,
}: FolderAuditReportViewProps) {
  const platform = getPlatformInfo(platformHint);
  const [activeTab, setActiveTab] = useState<AuditTab>("overview");
  const [revealError, setRevealError] = useState<string | null>(null);
  const [revealingPath, setRevealingPath] = useState<string | null>(null);
  const [copiedMarkdown, setCopiedMarkdown] = useState(false);

  // Alerts tab expand/collapse state
  const [expandedFindingIds, setExpandedFindingIds] = useState<Set<string>>(
    () => new Set(),
  );
  const [expandedClusterHashes, setExpandedClusterHashes] = useState<
    Set<string>
  >(() => new Set());

  // All files tab filter state
  const [fileQuery, setFileQuery] = useState("");
  const [fileFilter, setFileFilter] = useState<FileFilter>("ALL");
  const [selectedCategory, setSelectedCategory] = useState<string>("ALL");

  const handleReveal = async (path: string) => {
    setRevealError(null);
    setRevealingPath(path);
    try {
      await revealInFileManager(executionId, path);
    } catch (err) {
      setRevealError(
        err instanceof Error ? err.message : "Could not reveal file.",
      );
    } finally {
      setRevealingPath((curr) => (curr === path ? null : curr));
    }
  };

  const handleCopyMarkdown = async () => {
    if (!report) return;
    const md = buildAuditMarkdownReport(report, aiBrief);
    try {
      await navigator.clipboard.writeText(md);
      setCopiedMarkdown(true);
      window.setTimeout(() => setCopiedMarkdown(false), 2000);
    } catch {
      setRevealError("Could not copy report to clipboard.");
    }
  };

  const toggleFinding = (id: string) => {
    setExpandedFindingIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const toggleCluster = (hash: string) => {
    setExpandedClusterHashes((prev) => {
      const next = new Set(prev);
      if (next.has(hash)) next.delete(hash);
      else next.add(hash);
      return next;
    });
  };

  const filteredFiles = useMemo(() => {
    if (!report) return [];
    const q = fileQuery.trim().toLowerCase();
    return report.files.filter((file) => {
      if (fileFilter === "ALERTS" && !file.hasAlert) return false;
      if (fileFilter === "DUPLICATES" && !file.isDuplicate) return false;
      if (selectedCategory !== "ALL" && file.category !== selectedCategory) {
        return false;
      }
      if (!q) return true;
      return (
        file.name.toLowerCase().includes(q) ||
        file.relativePath.toLowerCase().includes(q) ||
        file.category.toLowerCase().includes(q)
      );
    });
  }, [report, fileQuery, fileFilter, selectedCategory]);

  // Graceful fallback for pre-Spec-0006 v1 folder-audit executions stored in SQLite history
  if (!report && legacyEntries) {
    return (
      <LegacyFolderAuditView
        rootDirectory={rootDirectory}
        entries={legacyEntries}
        revealingPath={revealingPath}
        revealError={revealError}
        revealLabel={platform.revealLabel}
        onReveal={(p) => void handleReveal(p)}
      />
    );
  }

  if (!report) {
    return null;
  }

  const healthMeta = gradeMeta(report.health.grade);
  const maxAgeBytes = Math.max(
    1,
    ...report.ageDistribution.map((b) => b.totalBytes),
  );
  const topCategoriesForFilter = report.categoryBreakdown
    .slice(0, 5)
    .map((c) => c.category);

  return (
    <section
      aria-label="Folder audit report"
      className="space-y-4 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)]"
    >
      {/* Hero Verdict Banner + Health Score Gauge */}
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
        <div className="flex min-w-0 flex-1 items-center gap-4">
          <HealthScoreGauge
            score={report.health.score}
            grade={report.health.grade}
          />
          <div className="min-w-0 flex-1 space-y-1.5">
            <div className="flex flex-wrap items-center gap-2">
              <h3 className="text-[16px] font-semibold tracking-[-0.01em] text-[var(--text-primary)]">
                Workspace Health Audit
              </h3>
              <Badge variant={healthMeta.variant}>{healthMeta.label}</Badge>
              <Badge variant="neutral">Read-Only</Badge>
            </div>
            <p className="text-[13px] leading-relaxed text-[var(--text-primary)]">
              {report.health.headline}
            </p>
            <p className="truncate font-mono text-[11px] text-[var(--text-muted)]">
              {report.rootDirectory}
            </p>
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-2">
          <Button
            type="button"
            size="sm"
            variant="secondary"
            onClick={() => void handleCopyMarkdown()}
          >
            {copiedMarkdown ? (
              <>
                <Check className="h-3.5 w-3.5 text-[var(--status-success)]" />
                Copied Markdown
              </>
            ) : (
              <>
                <Copy className="h-3.5 w-3.5" />
                Copy Report
              </>
            )}
          </Button>
        </div>
      </div>

      {/* Optional AI Executive Brief OR Offline Zero-LLM Note */}
      {aiBrief?.generated ? (
        <div className="space-y-3 rounded-xl border border-[var(--status-violet-border)] bg-[var(--status-violet-soft)] p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Sparkles className="h-4 w-4 text-[var(--status-violet)]" />
              <span className="text-xs font-semibold text-[var(--text-primary)]">
                AI Executive Workspace Brief
              </span>
              <Badge variant="violet">
                {aiBrief.providerId} · {aiBrief.modelId}
              </Badge>
            </div>
            <div className="flex flex-wrap items-center gap-1.5">
              {aiBrief.redactedFilesCount > 0 && (
                <Badge variant="success">
                  <ShieldCheck className="h-3 w-3" />
                  Privacy Shield: {aiBrief.redactedFilesCount} redacted locally
                </Badge>
              )}
              {aiBrief.droppedInvalidCitations > 0 && (
                <Badge variant="neutral">
                  {aiBrief.droppedInvalidCitations} unverified citation(s)
                  filtered
                </Badge>
              )}
            </div>
          </div>

          <p className="text-xs leading-relaxed text-[var(--text-primary)]">
            {aiBrief.executiveSummary}
          </p>

          {aiBrief.workspaceThemes.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-[11px] font-medium text-[var(--text-secondary)]">
                Themes:
              </span>
              {aiBrief.workspaceThemes.map((theme) => (
                <span
                  key={theme}
                  className="rounded-full border border-[var(--status-violet-border)] bg-[var(--bg-surface)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--text-primary)]"
                >
                  {theme}
                </span>
              ))}
            </div>
          )}

          {aiBrief.suggestedFolderStrategy && (
            <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-2 text-xs text-[var(--text-secondary)]">
              <span className="font-semibold text-[var(--text-primary)]">
                Recommended Structure:{" "}
              </span>
              {aiBrief.suggestedFolderStrategy}
            </div>
          )}

          {aiBrief.versionSprawlAdvice.length > 0 && (
            <div className="space-y-2">
              <div className="text-[11px] font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                Verified Version-Sprawl Recommendations
              </div>
              {aiBrief.versionSprawlAdvice.map((advice) => (
                <div
                  key={`${advice.groupLabel}-${advice.recommendedKeepPath}`}
                  className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-3 text-xs"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="font-semibold text-[var(--text-primary)]">
                      {advice.groupLabel}
                    </div>
                    <Badge variant="success">
                      Keep: {advice.recommendedKeepName}
                    </Badge>
                  </div>
                  <p className="mt-1 text-[var(--text-secondary)]">
                    {advice.rationale}
                  </p>
                  <div className="mt-2 flex flex-wrap items-center gap-1.5">
                    <span className="text-[11px] text-[var(--text-muted)]">
                      Review/archive:
                    </span>
                    {advice.reviewPaths.map((p) => (
                      <button
                        key={p}
                        type="button"
                        onClick={() => void handleReveal(p)}
                        className="inline-flex items-center gap-1 rounded-md border border-[var(--border-default)] bg-[var(--bg-canvas)] px-2 py-0.5 font-mono text-[11px] text-[var(--text-secondary)] hover:border-[var(--accent-primary)] hover:text-[var(--text-primary)] cursor-pointer"
                        title={platform.revealLabel}
                      >
                        <FolderOpen className="h-3 w-3" />
                        {baseNameOf(p)}
                      </button>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          )}

          {aiBrief.cleanupRecommendations.length > 0 && (
            <ul className="space-y-1 pl-4 text-xs text-[var(--text-secondary)] list-disc">
              {aiBrief.cleanupRecommendations.map((rec) => (
                <li key={rec}>{rec}</li>
              ))}
            </ul>
          )}
        </div>
      ) : (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3.5 py-2.5 text-xs text-[var(--text-secondary)]">
          <div className="flex items-center gap-2">
            <ShieldCheck className="h-4 w-4 shrink-0 text-[var(--status-success)]" />
            <span>
              Completed{" "}
              <strong className="text-[var(--text-primary)]">
                100% offline
              </strong>{" "}
              with zero LLM calls. Enable{" "}
              <span className="font-medium text-[var(--text-primary)]">
                Include AI Executive Insights
              </span>{" "}
              on your next run for workspace themes &amp; version-sprawl advice.
            </span>
          </div>
        </div>
      )}

      {/* 4-Card Impact Metric Strip */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="flex items-center gap-1.5 text-[11px] font-medium text-[var(--text-secondary)]">
            <Trash2 className="h-3.5 w-3.5 text-[var(--status-warning)]" />
            Reclaimable Space
          </div>
          <div className="mt-1.5 text-lg font-semibold tabular-nums text-[var(--text-primary)]">
            {formatBytes(report.summary.reclaimableBytes)}
          </div>
          <div className="mt-0.5 text-[11px] text-[var(--text-muted)]">
            {report.summary.duplicateFilesCount > 0
              ? `${report.summary.duplicateFilesCount} exact duplicate(s)`
              : "No duplicate waste"}
          </div>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="flex items-center gap-1.5 text-[11px] font-medium text-[var(--text-secondary)]">
            <ShieldAlert
              className={cn(
                "h-3.5 w-3.5",
                report.summary.highSeverityAlertsCount > 0
                  ? "text-[var(--status-danger)]"
                  : "text-[var(--status-info)]",
              )}
            />
            Hygiene Alerts
          </div>
          <div className="mt-1.5 text-lg font-semibold tabular-nums text-[var(--text-primary)]">
            {report.summary.hygieneAlertsCount}
          </div>
          <div className="mt-0.5 text-[11px] text-[var(--text-muted)]">
            {report.summary.highSeverityAlertsCount > 0
              ? `${report.summary.highSeverityAlertsCount} high priority`
              : "No critical risks"}
          </div>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="flex items-center gap-1.5 text-[11px] font-medium text-[var(--text-secondary)]">
            <Clock className="h-3.5 w-3.5 text-[var(--accent-primary)]" />
            Stale ({report.staleThresholdDays}d+)
          </div>
          <div className="mt-1.5 text-lg font-semibold tabular-nums text-[var(--text-primary)]">
            {report.summary.staleFilesCount}
          </div>
          <div className="mt-0.5 text-[11px] text-[var(--text-muted)]">
            {formatBytes(report.summary.staleBytes)} untouched
          </div>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="flex items-center gap-1.5 text-[11px] font-medium text-[var(--text-secondary)]">
            <HardDrive className="h-3.5 w-3.5 text-[var(--text-muted)]" />
            Total Footprint
          </div>
          <div className="mt-1.5 text-lg font-semibold tabular-nums text-[var(--text-primary)]">
            {formatBytes(report.summary.totalBytes)}
          </div>
          <div className="mt-0.5 text-[11px] text-[var(--text-muted)]">
            {report.summary.regularFiles} files · {report.summary.subfolders}{" "}
            folders
          </div>
        </div>
      </div>

      {revealError && (
        <div
          role="alert"
          className="rounded-lg border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3 py-2 text-xs text-[var(--status-danger)]"
        >
          {revealError}
        </div>
      )}

      {/* 4 Segmented Insight Tabs */}
      <Tabs
        value={activeTab}
        onValueChange={(v) => setActiveTab(v as AuditTab)}
        className="space-y-4"
      >
        <TabsList className="grid w-full grid-cols-2 gap-1 bg-[var(--bg-sidebar)] sm:grid-cols-4">
          <TabsTrigger value="overview" className="text-xs">
            Overview &amp; Actions
          </TabsTrigger>
          <TabsTrigger value="storage" className="text-xs">
            Storage Breakdown
          </TabsTrigger>
          <TabsTrigger value="alerts" className="text-xs">
            Duplicates &amp; Alerts
            {report.summary.hygieneAlertsCount > 0 && (
              <span className="ml-1.5 rounded-full bg-[var(--bg-surface)] px-1.5 py-0.2 tabular-nums text-[10px] font-semibold">
                {report.summary.hygieneAlertsCount}
              </span>
            )}
          </TabsTrigger>
          <TabsTrigger value="files" className="text-xs">
            All Files ({report.summary.regularFiles})
          </TabsTrigger>
        </TabsList>

        {/* TAB 1: Overview & Recommended Actions */}
        <TabsContent value="overview" className="space-y-4">
          {report.recommendations.length > 0 ? (
            <div className="space-y-2.5">
              <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                Recommended Next Actions
              </h4>
              <div className="space-y-2">
                {report.recommendations.map((rec) => (
                  <div
                    key={rec.id}
                    className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)] p-3.5"
                  >
                    <div className="min-w-0 flex-1 space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <Badge variant={severityBadgeVariant(rec.priority)}>
                          {rec.priority}
                        </Badge>
                        <span className="text-xs font-semibold text-[var(--text-primary)]">
                          {rec.title}
                        </span>
                      </div>
                      <p className="text-xs text-[var(--text-secondary)]">
                        {rec.impactSummary}
                      </p>
                    </div>
                    {rec.actionType === "HANDOFF_WORKFLOW" &&
                      rec.targetWorkflowId &&
                      onHandoffWorkflow && (
                        <Button
                          type="button"
                          size="sm"
                          variant={
                            rec.priority === "HIGH" ? "primary" : "secondary"
                          }
                          onClick={() =>
                            onHandoffWorkflow(
                              rec.targetWorkflowId!,
                              rec.prefillInputs ?? undefined,
                            )
                          }
                        >
                          {workflowButtonLabel(rec.targetWorkflowId)}
                          <ArrowRight className="h-3.5 w-3.5" />
                        </Button>
                      )}
                    {rec.actionType === "INSPECT_TAB" && (
                      <Button
                        type="button"
                        size="sm"
                        variant="secondary"
                        onClick={() => setActiveTab("alerts")}
                      >
                        Inspect Findings
                        <ArrowRight className="h-3.5 w-3.5" />
                      </Button>
                    )}
                  </div>
                ))}
              </div>
            </div>
          ) : (
            <div className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-4 py-6 text-center text-xs text-[var(--text-secondary)]">
              No immediate cleanup actions needed — this workspace is already in
              great shape.
            </div>
          )}

          {/* Transparent Health Score Breakdown */}
          <div className="space-y-2">
            <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
              Health Score Breakdown
            </h4>
            {report.health.deductions.length === 0 ? (
              <div className="flex items-center gap-2 rounded-xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] px-3.5 py-3 text-xs text-[var(--text-primary)]">
                <ShieldCheck className="h-4 w-4 text-[var(--status-success)]" />
                <span>
                  100 / 100 — Zero deductions across duplicates, hygiene risks,
                  installers, and staleness.
                </span>
              </div>
            ) : (
              <div className="divide-y divide-[var(--border-subtle)] rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]">
                {report.health.deductions.map((d) => (
                  <div
                    key={d.code}
                    className="flex items-center justify-between gap-3 px-3.5 py-2.5 text-xs"
                  >
                    <span className="text-[var(--text-primary)]">
                      {d.summary}
                    </span>
                    <span className="shrink-0 rounded-md bg-[var(--status-danger-soft)] px-2 py-0.5 font-mono text-[11px] font-semibold tabular-nums text-[var(--status-danger)]">
                      {d.points} pts
                    </span>
                  </div>
                ))}
              </div>
            )}
          </div>
        </TabsContent>

        {/* TAB 2: Storage Breakdown */}
        <TabsContent value="storage" className="space-y-5">
          {/* Category Bar Chart */}
          {report.categoryBreakdown.length > 0 && (
            <div className="space-y-3">
              <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                Storage by Category
              </h4>
              <div className="flex h-3 w-full overflow-hidden rounded-full bg-[var(--bg-canvas)] ring-1 ring-[var(--border-subtle)]">
                {report.categoryBreakdown.map((cat, idx) => (
                  <div
                    key={cat.category}
                    style={{ width: `${Math.max(cat.percentOfBytes, 1)}%` }}
                    className={cn(
                      CATEGORY_PALETTE[idx % CATEGORY_PALETTE.length],
                      "h-full transition-all",
                    )}
                    title={`${cat.category}: ${formatBytes(cat.totalBytes)} (${cat.percentOfBytes}%)`}
                  />
                ))}
              </div>
              <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                {report.categoryBreakdown.map((cat, idx) => (
                  <div
                    key={cat.category}
                    className="flex items-center justify-between gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3 py-2 text-xs"
                  >
                    <div className="flex min-w-0 items-center gap-2">
                      <span
                        className={cn(
                          "h-2.5 w-2.5 shrink-0 rounded-full",
                          CATEGORY_PALETTE[idx % CATEGORY_PALETTE.length],
                        )}
                      />
                      <span className="truncate font-medium text-[var(--text-primary)]">
                        {cat.category}
                      </span>
                      <span className="text-[11px] text-[var(--text-muted)]">
                        ({cat.fileCount})
                      </span>
                    </div>
                    <div className="shrink-0 tabular-nums text-[11px] text-[var(--text-secondary)]">
                      {formatBytes(cat.totalBytes)} · {cat.percentOfBytes}%
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}

          {/* Top Space Hogs */}
          {report.largestFiles.length > 0 && (
            <div className="space-y-2.5">
              <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                Top Space Hogs
              </h4>
              <div className="divide-y divide-[var(--border-subtle)] rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]">
                {report.largestFiles.map((file) => (
                  <div
                    key={file.path}
                    className="flex flex-wrap items-center justify-between gap-3 px-3.5 py-2.5 text-xs"
                  >
                    <div className="min-w-0 flex-1 space-y-1">
                      <div className="flex items-center gap-2">
                        <FileText className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                        <span className="truncate font-mono font-medium text-[var(--text-primary)]">
                          {file.relativePath}
                        </span>
                        <Badge variant="neutral">{file.category}</Badge>
                      </div>
                      <div className="h-1.5 w-full max-w-xs overflow-hidden rounded-full bg-[var(--bg-surface)]">
                        <div
                          className="h-full rounded-full bg-[var(--accent-primary)]"
                          style={{
                            width: `${Math.min(100, Math.max(2, file.percentOfBytes))}%`,
                          }}
                        />
                      </div>
                    </div>
                    <div className="flex shrink-0 items-center gap-2.5">
                      <span className="tabular-nums text-[11px] text-[var(--text-muted)]">
                        {formatAgeDays(file.ageDays)}
                      </span>
                      <span className="font-mono text-[11px] font-semibold tabular-nums text-[var(--text-primary)]">
                        {formatBytes(file.sizeBytes)} ({file.percentOfBytes}%)
                      </span>
                      <Button
                        type="button"
                        size="sm"
                        variant="ghost"
                        className="h-7 px-2 text-[11px]"
                        disabled={revealingPath === file.path}
                        onClick={() => void handleReveal(file.path)}
                        title={platform.revealLabel}
                      >
                        <FolderOpen className="h-3 w-3" />
                        Reveal
                      </Button>
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}

          {/* Subfolder Rollup & Age Distribution side-by-side */}
          <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
            <div className="space-y-2.5">
              <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                Subfolder Rollup
              </h4>
              {report.subfolderRollup.length === 0 ? (
                <div className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-3.5 py-5 text-center text-xs text-[var(--text-muted)]">
                  No nested subfolders with files detected.
                </div>
              ) : (
                <div className="divide-y divide-[var(--border-subtle)] rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]">
                  {report.subfolderRollup.map((sub) => (
                    <div
                      key={sub.relativePath}
                      className="flex items-center justify-between gap-2 px-3.5 py-2.5 text-xs"
                    >
                      <div className="flex min-w-0 items-center gap-2">
                        <Folder className="h-3.5 w-3.5 shrink-0 text-[var(--accent-primary-hover)]" />
                        <span className="truncate font-mono text-[var(--text-primary)]">
                          {sub.relativePath}/
                        </span>
                        <span className="shrink-0 text-[11px] text-[var(--text-muted)]">
                          {sub.fileCount} files
                        </span>
                      </div>
                      <span className="shrink-0 tabular-nums text-[11px] font-medium text-[var(--text-secondary)]">
                        {formatBytes(sub.totalBytes)} ({sub.percentOfBytes}%)
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </div>

            <div className="space-y-2.5">
              <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                File Age &amp; Staleness
              </h4>
              <div className="space-y-2.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
                {report.ageDistribution.map((bucket) => {
                  const widthPct = Math.round(
                    (bucket.totalBytes / maxAgeBytes) * 100,
                  );
                  const isOld =
                    bucket.bucket === "STALE_90_365D" ||
                    bucket.bucket === "DORMANT_OVER_1Y";
                  return (
                    <div key={bucket.bucket} className="space-y-1 text-xs">
                      <div className="flex items-center justify-between">
                        <span className="font-medium text-[var(--text-primary)]">
                          {bucket.label}
                        </span>
                        <span className="tabular-nums text-[11px] text-[var(--text-secondary)]">
                          {bucket.fileCount} files ·{" "}
                          {formatBytes(bucket.totalBytes)}
                        </span>
                      </div>
                      <div className="h-2 w-full overflow-hidden rounded-full bg-[var(--bg-surface)]">
                        <div
                          className={cn(
                            "h-full rounded-full",
                            isOld
                              ? "bg-[var(--status-warning)]"
                              : "bg-[var(--status-info)]",
                          )}
                          style={{
                            width: `${bucket.fileCount > 0 ? Math.max(4, widthPct) : 0}%`,
                          }}
                        />
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          </div>
        </TabsContent>

        {/* TAB 3: Duplicates & Alerts */}
        <TabsContent value="alerts" className="space-y-5">
          {/* Hygiene & Privacy Findings */}
          <div className="space-y-2.5">
            <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
              Hygiene, Privacy &amp; Security Findings ({report.findings.length}
              )
            </h4>
            {report.findings.length === 0 ? (
              <div className="flex items-center gap-2 rounded-xl border border-[var(--status-success-border)] bg-[var(--status-success-soft)] px-4 py-4 text-xs text-[var(--text-primary)]">
                <ShieldCheck className="h-4 w-4 text-[var(--status-success)]" />
                <span>
                  No extension mismatches, exposed credentials, installers, or
                  clutter alerts found.
                </span>
              </div>
            ) : (
              <div className="space-y-2">
                {report.findings.map((finding) => {
                  const isOpen = expandedFindingIds.has(finding.id);
                  return (
                    <div
                      key={finding.id}
                      className="rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)]"
                    >
                      <button
                        type="button"
                        onClick={() => toggleFinding(finding.id)}
                        className="flex w-full items-start justify-between gap-3 p-3.5 text-left cursor-pointer"
                      >
                        <div className="flex min-w-0 items-start gap-2.5">
                          {finding.severity === "HIGH" ? (
                            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-danger)]" />
                          ) : finding.severity === "MEDIUM" ? (
                            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-warning)]" />
                          ) : (
                            <Info className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-info)]" />
                          )}
                          <div className="min-w-0 space-y-0.5">
                            <div className="flex flex-wrap items-center gap-2">
                              <Badge
                                variant={severityBadgeVariant(finding.severity)}
                              >
                                {finding.severity}
                              </Badge>
                              <span className="text-xs font-semibold text-[var(--text-primary)]">
                                {finding.title}
                              </span>
                            </div>
                            <p className="text-xs text-[var(--text-secondary)]">
                              {finding.detail}
                            </p>
                          </div>
                        </div>
                        <div className="flex shrink-0 items-center gap-1.5 text-[11px] text-[var(--text-muted)]">
                          <span>{finding.paths.length} item(s)</span>
                          {isOpen ? (
                            <ChevronDown className="h-3.5 w-3.5" />
                          ) : (
                            <ChevronRight className="h-3.5 w-3.5" />
                          )}
                        </div>
                      </button>

                      {isOpen && finding.paths.length > 0 && (
                        <div className="divide-y divide-[var(--border-subtle)] border-t border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3.5 py-1">
                          {finding.paths.slice(0, 20).map((p) => (
                            <div
                              key={p}
                              className="flex items-center justify-between gap-2 py-2 text-xs"
                            >
                              <span className="truncate font-mono text-[var(--text-primary)]">
                                {p}
                              </span>
                              <Button
                                type="button"
                                size="sm"
                                variant="ghost"
                                className="h-7 shrink-0 px-2 text-[11px]"
                                disabled={revealingPath === p}
                                onClick={() => void handleReveal(p)}
                                title={platform.revealLabel}
                              >
                                <FolderOpen className="h-3 w-3" />
                                Reveal
                              </Button>
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          {/* Exact SHA-256 Duplicate Clusters */}
          <div className="space-y-2.5">
            <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
              Exact SHA-256 Duplicate Clusters (
              {report.duplicateClusters.length})
            </h4>
            {report.duplicateClusters.length === 0 ? (
              <div className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-4 py-5 text-center text-xs text-[var(--text-muted)]">
                No byte-identical duplicate files found.
              </div>
            ) : (
              <div className="space-y-2">
                {report.duplicateClusters.map((cluster) => {
                  const isOpen = expandedClusterHashes.has(
                    cluster.sha256Prefix,
                  );
                  return (
                    <div
                      key={cluster.sha256Prefix}
                      className="rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)]"
                    >
                      <button
                        type="button"
                        onClick={() => toggleCluster(cluster.sha256Prefix)}
                        className="flex w-full items-center justify-between gap-3 p-3.5 text-left cursor-pointer"
                      >
                        <div className="flex min-w-0 items-center gap-2.5">
                          <Files className="h-4 w-4 shrink-0 text-[var(--status-warning)]" />
                          <div className="min-w-0">
                            <div className="truncate font-mono text-xs font-semibold text-[var(--text-primary)]">
                              {cluster.canonicalName}
                            </div>
                            <div className="text-[11px] text-[var(--text-secondary)]">
                              {cluster.duplicatePaths.length} redundant copy(s)
                              · SHA {cluster.sha256Prefix}…
                            </div>
                          </div>
                        </div>
                        <div className="flex shrink-0 items-center gap-2">
                          <Badge variant="warning">
                            Save {formatBytes(cluster.wastedBytes)}
                          </Badge>
                          {isOpen ? (
                            <ChevronDown className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                          ) : (
                            <ChevronRight className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                          )}
                        </div>
                      </button>

                      {isOpen && (
                        <div className="space-y-1.5 border-t border-[var(--border-subtle)] bg-[var(--bg-surface)] p-3 text-xs">
                          <div className="flex items-center justify-between gap-2 rounded-lg border border-[var(--status-success-border)] bg-[var(--status-success-soft)] px-2.5 py-1.5">
                            <div className="flex min-w-0 items-center gap-2">
                              <Badge variant="success">Keep</Badge>
                              <span className="truncate font-mono text-[var(--text-primary)]">
                                {cluster.canonicalPath}
                              </span>
                            </div>
                            <Button
                              type="button"
                              size="sm"
                              variant="ghost"
                              className="h-6 px-2 text-[11px]"
                              onClick={() =>
                                void handleReveal(cluster.canonicalPath)
                              }
                            >
                              Reveal
                            </Button>
                          </div>
                          {cluster.duplicatePaths.map((dupPath) => (
                            <div
                              key={dupPath}
                              className="flex items-center justify-between gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-2.5 py-1.5"
                            >
                              <div className="flex min-w-0 items-center gap-2">
                                <Badge variant="warning">Duplicate</Badge>
                                <span className="truncate font-mono text-[var(--text-secondary)]">
                                  {dupPath}
                                </span>
                              </div>
                              <Button
                                type="button"
                                size="sm"
                                variant="ghost"
                                className="h-6 px-2 text-[11px]"
                                onClick={() => void handleReveal(dupPath)}
                              >
                                Reveal
                              </Button>
                            </div>
                          ))}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </div>

          {/* Near-Duplicate Version Sprawl Groups */}
          {report.versionSprawlGroups.length > 0 && (
            <div className="space-y-2.5">
              <h4 className="text-xs font-semibold uppercase tracking-wider text-[var(--text-secondary)]">
                Version Sprawl Candidates ({report.versionSprawlGroups.length})
              </h4>
              <div className="space-y-2">
                {report.versionSprawlGroups.map((group) => (
                  <div
                    key={group.baseStem}
                    className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5 text-xs"
                  >
                    <div className="mb-2 flex items-center gap-2">
                      <Layers className="h-3.5 w-3.5 text-[var(--status-info)]" />
                      <span className="font-semibold capitalize text-[var(--text-primary)]">
                        {group.baseStem}
                      </span>
                      <Badge variant="info">
                        {group.files.length} versions
                      </Badge>
                    </div>
                    <div className="divide-y divide-[var(--border-subtle)] rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)]">
                      {group.files.map((f) => (
                        <div
                          key={f.path}
                          className="flex items-center justify-between gap-2 px-3 py-1.5"
                        >
                          <span className="truncate font-mono text-[var(--text-primary)]">
                            {f.relativePath}
                          </span>
                          <div className="flex shrink-0 items-center gap-2">
                            <span className="tabular-nums text-[11px] text-[var(--text-muted)]">
                              {formatBytes(f.sizeBytes)} ·{" "}
                              {formatAgeDays(f.ageDays)}
                            </span>
                            <Button
                              type="button"
                              size="sm"
                              variant="ghost"
                              className="h-6 px-2 text-[11px]"
                              onClick={() => void handleReveal(f.path)}
                            >
                              Reveal
                            </Button>
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}
        </TabsContent>

        {/* TAB 4: Searchable & Filterable All Files */}
        <TabsContent value="files" className="space-y-3">
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative min-w-[200px] flex-1">
              <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--text-muted)]" />
              <Input
                type="text"
                value={fileQuery}
                onChange={(e) => setFileQuery(e.target.value)}
                placeholder="Filter by filename, path, or category…"
                className="h-8 pl-8 text-xs"
              />
            </div>

            <div className="flex flex-wrap items-center gap-1">
              {(
                [
                  ["ALL", "All"],
                  ["ALERTS", "Alerts"],
                  ["DUPLICATES", "Duplicates"],
                ] as const
              ).map(([key, label]) => (
                <button
                  key={key}
                  type="button"
                  onClick={() => setFileFilter(key)}
                  className={cn(
                    "rounded-md border px-2.5 py-1 text-[11px] font-medium transition-colors cursor-pointer",
                    fileFilter === key
                      ? "border-[var(--accent-primary)] bg-[var(--accent-soft)] text-[var(--text-primary)]"
                      : "border-[var(--border-default)] bg-[var(--bg-canvas)] text-[var(--text-secondary)] hover:text-[var(--text-primary)]",
                  )}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>

          {topCategoriesForFilter.length > 1 && (
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-[11px] text-[var(--text-muted)]">
                Category:
              </span>
              <button
                type="button"
                onClick={() => setSelectedCategory("ALL")}
                className={cn(
                  "rounded-full border px-2 py-0.5 text-[11px] cursor-pointer",
                  selectedCategory === "ALL"
                    ? "border-[var(--accent-primary)] bg-[var(--accent-soft)] text-[var(--text-primary)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-canvas)] text-[var(--text-secondary)]",
                )}
              >
                All
              </button>
              {topCategoriesForFilter.map((cat) => (
                <button
                  key={cat}
                  type="button"
                  onClick={() => setSelectedCategory(cat)}
                  className={cn(
                    "rounded-full border px-2 py-0.5 text-[11px] cursor-pointer",
                    selectedCategory === cat
                      ? "border-[var(--accent-primary)] bg-[var(--accent-soft)] text-[var(--text-primary)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-canvas)] text-[var(--text-secondary)]",
                  )}
                >
                  {cat}
                </button>
              ))}
            </div>
          )}

          {(report.filesTruncated || report.scanTruncated) && (
            <p className="text-[11px] text-[var(--text-muted)]">
              Showing top {report.files.length} prioritized files (alerts,
              duplicates, and largest files first).
            </p>
          )}

          {filteredFiles.length === 0 ? (
            <p className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-4 py-6 text-center text-xs text-[var(--text-muted)]">
              No files match the current filter.
            </p>
          ) : (
            <div className="max-h-96 divide-y divide-[var(--border-subtle)] overflow-y-auto rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]">
              {filteredFiles.map((file) => (
                <div
                  key={file.path}
                  className="flex items-center justify-between gap-3 px-3.5 py-2 text-xs hover:bg-[var(--bg-surface-hover)]"
                >
                  <div className="flex min-w-0 flex-1 items-center gap-2">
                    <FileText className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                    <span className="truncate font-mono text-[var(--text-primary)]">
                      {file.relativePath}
                    </span>
                    <Badge variant="neutral" className="shrink-0">
                      {file.category}
                    </Badge>
                    {file.isDuplicate && (
                      <Badge variant="warning" className="shrink-0">
                        Dup
                      </Badge>
                    )}
                    {file.hasAlert && (
                      <Badge variant="danger" className="shrink-0">
                        Alert
                      </Badge>
                    )}
                  </div>
                  <div className="flex shrink-0 items-center gap-2.5">
                    <span className="tabular-nums text-[11px] text-[var(--text-muted)]">
                      {formatAgeDays(file.ageDays)}
                    </span>
                    <span className="w-16 text-right font-mono tabular-nums text-[11px] text-[var(--text-secondary)]">
                      {formatBytes(file.sizeBytes)}
                    </span>
                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      className="h-7 px-2 text-[11px]"
                      disabled={revealingPath === file.path}
                      onClick={() => void handleReveal(file.path)}
                      title={platform.revealLabel}
                    >
                      <FolderOpen className="h-3 w-3" />
                      Reveal
                    </Button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </TabsContent>
      </Tabs>
    </section>
  );
}

/** Graceful read-only fallback for pre-Spec-0006 v1 folder-audit executions in SQLite history. */
function LegacyFolderAuditView({
  rootDirectory,
  entries,
  revealingPath,
  revealError,
  revealLabel,
  onReveal,
}: {
  rootDirectory: string;
  entries: FolderAuditEntry[];
  revealingPath: string | null;
  revealError: string | null;
  revealLabel: string;
  onReveal: (path: string) => void;
}) {
  const files = entries.filter((e) => !e.isDir);
  const folders = entries.filter((e) => e.isDir);
  const totalBytes = files.reduce((acc, e) => acc + (e.sizeBytes || 0), 0);

  return (
    <section
      aria-label="Folder audit report"
      className="space-y-4 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)]"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="min-w-0">
          <h3 className="text-[15px] font-semibold text-[var(--text-primary)]">
            Folder Audit Report (v1 Legacy Run)
          </h3>
          <p className="mt-0.5 truncate font-mono text-xs text-[var(--text-muted)]">
            {rootDirectory}
          </p>
        </div>
        <Badge variant="neutral">Read-Only Summary</Badge>
      </div>
      <div className="grid grid-cols-3 gap-3">
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3 text-xs">
          <div className="text-[var(--text-muted)]">Files</div>
          <div className="mt-1 text-lg font-semibold tabular-nums">
            {files.length}
          </div>
        </div>
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3 text-xs">
          <div className="text-[var(--text-muted)]">Subfolders</div>
          <div className="mt-1 text-lg font-semibold tabular-nums">
            {folders.length}
          </div>
        </div>
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3 text-xs">
          <div className="text-[var(--text-muted)]">Total Size</div>
          <div className="mt-1 text-lg font-semibold tabular-nums">
            {formatBytes(totalBytes)}
          </div>
        </div>
      </div>
      {revealError && (
        <div
          role="alert"
          className="rounded-lg border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3 py-2 text-xs text-[var(--status-danger)]"
        >
          {revealError}
        </div>
      )}
      <div className="max-h-72 divide-y divide-[var(--border-subtle)] overflow-y-auto rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)]">
        {entries.map((entry) => (
          <div
            key={entry.path}
            className="flex items-center justify-between gap-3 px-3.5 py-2 text-xs"
          >
            <div className="flex min-w-0 items-center gap-2">
              {entry.isDir ? (
                <Folder className="h-3.5 w-3.5 shrink-0 text-[var(--accent-primary-hover)]" />
              ) : (
                <FileText className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
              )}
              <span className="truncate font-mono text-[var(--text-primary)]">
                {entry.name}
              </span>
            </div>
            <div className="flex shrink-0 items-center gap-2">
              <span className="tabular-nums text-[11px] text-[var(--text-muted)]">
                {entry.isDir ? "Folder" : formatBytes(entry.sizeBytes)}
              </span>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                className="h-7 px-2 text-[11px]"
                disabled={revealingPath === entry.path}
                onClick={() => onReveal(entry.path)}
                title={revealLabel}
              >
                <FolderOpen className="h-3 w-3" />
                Reveal
              </Button>
            </div>
          </div>
        ))}
      </div>
    </section>
  );
}
