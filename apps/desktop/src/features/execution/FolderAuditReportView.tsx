import { FileText, Folder, FolderOpen } from "lucide-react";
import { useMemo, useState } from "react";
import { revealInFileManager } from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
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
  entries: FolderAuditEntry[];
  platformHint?: string | null;
}

function extensionOf(name: string): string {
  const dot = name.lastIndexOf(".");
  if (dot <= 0 || dot === name.length - 1) return "no ext";
  return name.slice(dot).toLowerCase();
}

export function FolderAuditReportView({
  executionId,
  rootDirectory,
  entries,
  platformHint,
}: FolderAuditReportViewProps) {
  const platform = getPlatformInfo(platformHint);
  const [revealError, setRevealError] = useState<string | null>(null);
  const [revealingPath, setRevealingPath] = useState<string | null>(null);

  const stats = useMemo(() => {
    let files = 0;
    let folders = 0;
    let totalBytes = 0;
    const extCounts = new Map<string, number>();

    for (const entry of entries) {
      if (entry.isDir) {
        folders += 1;
      } else {
        files += 1;
        totalBytes += entry.sizeBytes || 0;
        const ext = extensionOf(entry.name);
        extCounts.set(ext, (extCounts.get(ext) ?? 0) + 1);
      }
    }

    const topExtensions = Array.from(extCounts.entries())
      .sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]))
      .slice(0, 8);

    const sortedEntries = [...entries].sort((a, b) => {
      if (a.isDir !== b.isDir) return a.isDir ? -1 : 1;
      return a.name.localeCompare(b.name);
    });

    return { files, folders, totalBytes, topExtensions, sortedEntries };
  }, [entries]);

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

  return (
    <section
      aria-label="Folder audit report"
      className="space-y-4 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)]"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="min-w-0">
          <h3 className="text-[15px] font-semibold text-[var(--text-primary)]">
            Folder Audit Report
          </h3>
          <p className="mt-0.5 truncate font-mono text-xs text-[var(--text-muted)]">
            {rootDirectory}
          </p>
        </div>
        <Badge variant="success">Read-Only Summary</Badge>
      </div>

      {/* 4-Column Metric Strip */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            Total Entries
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--text-primary)]">
            {entries.length}
          </div>
        </div>
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            Files
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--accent-primary-hover)]">
            {stats.files}
          </div>
        </div>
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            Subfolders
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--text-primary)]">
            {stats.folders}
          </div>
        </div>
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <div className="text-[11px] font-medium text-[var(--text-muted)]">
            Total Size
          </div>
          <div className="mt-1 text-xl font-semibold tabular-nums text-[var(--text-primary)]">
            {formatBytes(stats.totalBytes)}
          </div>
        </div>
      </div>

      {/* File Type Breakdown */}
      {stats.topExtensions.length > 0 && (
        <div className="flex flex-wrap items-center gap-1.5">
          <span className="mr-1 text-[11px] font-medium text-[var(--text-muted)]">
            By type:
          </span>
          {stats.topExtensions.map(([ext, count]) => (
            <span
              key={ext}
              className="inline-flex items-center gap-1 rounded-md border border-[var(--border-default)] bg-[var(--bg-canvas)] px-2 py-0.5 font-mono text-[11px] text-[var(--text-secondary)]"
            >
              <span>{ext}</span>
              <span className="text-[var(--text-muted)]">×{count}</span>
            </span>
          ))}
        </div>
      )}

      {revealError && (
        <div
          role="alert"
          className="rounded-lg border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3 py-2 text-xs text-[var(--status-danger)]"
        >
          {revealError}
        </div>
      )}

      {/* Entries List */}
      {stats.sortedEntries.length === 0 ? (
        <p className="rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-4 py-6 text-center text-xs text-[var(--text-muted)]">
          This folder is empty.
        </p>
      ) : (
        <div className="max-h-80 overflow-y-auto rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] divide-y divide-[var(--border-subtle)]">
          {stats.sortedEntries.map((entry) => (
            <div
              key={entry.path}
              className="flex items-center justify-between gap-3 px-3.5 py-2 text-xs hover:bg-[var(--bg-surface-hover)]"
            >
              <div className="flex min-w-0 flex-1 items-center gap-2.5">
                {entry.isDir ? (
                  <Folder className="h-3.5 w-3.5 shrink-0 text-[var(--accent-primary-hover)]" />
                ) : (
                  <FileText className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                )}
                <span className="truncate font-mono text-[var(--text-primary)]">
                  {entry.name}
                </span>
              </div>
              <div className="flex shrink-0 items-center gap-2.5">
                <span className="tabular-nums text-[11px] text-[var(--text-muted)]">
                  {entry.isDir ? "Folder" : formatBytes(entry.sizeBytes)}
                </span>
                <Button
                  type="button"
                  size="sm"
                  variant="ghost"
                  className="h-7 px-2 text-[11px]"
                  disabled={revealingPath === entry.path}
                  onClick={() => void handleReveal(entry.path)}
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
    </section>
  );
}
