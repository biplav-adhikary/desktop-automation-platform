import {
  AlertCircle,
  ExternalLink,
  FileSearch,
  FileText,
  FolderOpen,
  Image as ImageIcon,
  ShieldCheck,
  Sparkles,
} from "lucide-react";
import { useState } from "react";
import {
  openFileInDefaultApp,
  revealInFileManager,
  type DocumentMatch,
  type DocumentSearchResult,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { formatBytes } from "@/lib/format";
import { getPlatformInfo } from "@/lib/platform";

export interface DocumentResultsViewProps {
  executionId: string;
  result: DocumentSearchResult;
  platformHint?: string | null;
}

function confidenceVariant(confidence: DocumentMatch["confidence"]) {
  if (confidence === "HIGH") return "success" as const;
  if (confidence === "MEDIUM") return "violet" as const;
  return "warning" as const;
}

export function DocumentResultsView({
  executionId,
  result,
  platformHint,
}: DocumentResultsViewProps) {
  const platform = getPlatformInfo(platformHint);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busyPath, setBusyPath] = useState<string | null>(null);

  const handleReveal = async (path: string) => {
    setActionError(null);
    setBusyPath(path);
    try {
      await revealInFileManager(executionId, path);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyPath(null);
    }
  };

  const handleOpen = async (path: string) => {
    setActionError(null);
    setBusyPath(path);
    try {
      await openFileInDefaultApp(executionId, path);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyPath(null);
    }
  };

  const totalTokens = (result.inputTokens ?? 0) + (result.outputTokens ?? 0);

  return (
    <section className="space-y-4 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)]">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <Sparkles className="h-4 w-4 text-[var(--status-violet)]" />
            <h3 className="text-sm font-semibold text-[var(--text-primary)]">
              Verified Search Results
            </h3>
            <Badge variant="success">
              <ShieldCheck className="h-3 w-3" />
              {result.matches.length} verified match
              {result.matches.length === 1 ? "" : "es"}
            </Badge>
          </div>
          <p className="mt-1 text-xs text-[var(--text-secondary)]">
            Query:{" "}
            <span className="font-medium text-[var(--text-primary)]">
              “{result.query}”
            </span>
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-1.5 text-[11px] text-[var(--text-muted)]">
          {result.providerId && result.modelId && (
            <Badge variant={result.locality === "LOCAL" ? "success" : "violet"}>
              {result.providerId} · {result.modelId}
            </Badge>
          )}
          <Badge variant="neutral">
            {result.candidatesEvaluated} / {result.totalScanned} analyzed
          </Badge>
          {totalTokens > 0 && (
            <Badge variant="neutral">
              {totalTokens.toLocaleString()} tokens
            </Badge>
          )}
        </div>
      </header>

      {actionError && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]"
        >
          <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-danger)]" />
          <span>{actionError}</span>
        </div>
      )}

      {result.matches.length === 0 ? (
        <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-[var(--border-default)] bg-[var(--bg-canvas)] px-6 py-10 text-center">
          <FileSearch className="mb-2.5 h-6 w-6 text-[var(--text-muted)]" />
          <div className="text-xs font-semibold text-[var(--text-primary)]">
            No matching documents found
          </div>
          <p className="mt-1 max-w-md text-xs text-[var(--text-secondary)]">
            Scanned {result.totalScanned} item(s) and evaluated{" "}
            {result.candidatesEvaluated} candidate(s) in{" "}
            <span className="font-mono">{result.rootDirectory}</span>, but none
            matched your query. Try broadening your phrasing or enabling
            subfolders.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {result.matches.map((match) => {
            const isImage =
              match.mimeType.startsWith("image/") ||
              match.extractionMethod === "vision_ocr";
            const isBusy = busyPath === match.path;

            return (
              <article
                key={match.docId}
                className="space-y-3 rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)] p-4 transition-colors hover:border-[var(--border-strong)]"
              >
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="flex min-w-0 flex-1 items-start gap-3">
                    <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--accent-primary)]">
                      {isImage ? (
                        <ImageIcon className="h-4 w-4 text-[var(--status-info)]" />
                      ) : (
                        <FileText className="h-4 w-4 text-[var(--status-violet)]" />
                      )}
                    </div>
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="text-xs font-semibold text-[var(--text-muted)] tabular-nums">
                          #{match.rank}
                        </span>
                        <h4 className="truncate text-sm font-semibold text-[var(--text-primary)]">
                          {match.fileName}
                        </h4>
                        <Badge variant={confidenceVariant(match.confidence)}>
                          {match.relevanceScore}% · {match.confidence}
                        </Badge>
                        {match.extractionMethod === "vision_ocr" && (
                          <Badge variant="info">On-device OCR</Badge>
                        )}
                      </div>
                      <div className="mt-0.5 flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--text-muted)]">
                        <span className="break-all">{match.relativePath}</span>
                        <span>·</span>
                        <span>{formatBytes(match.sizeBytes)}</span>
                      </div>
                    </div>
                  </div>

                  <div className="flex shrink-0 items-center gap-1.5">
                    <Button
                      type="button"
                      size="sm"
                      variant="secondary"
                      disabled={isBusy}
                      onClick={() => void handleReveal(match.path)}
                    >
                      <FolderOpen className="h-3.5 w-3.5" />
                      {platform.revealLabel}
                    </Button>
                    <Button
                      type="button"
                      size="sm"
                      variant="primary"
                      disabled={isBusy}
                      onClick={() => void handleOpen(match.path)}
                    >
                      <ExternalLink className="h-3.5 w-3.5" />
                      Open
                    </Button>
                  </div>
                </div>

                <div className="space-y-1.5 text-xs">
                  <p className="leading-relaxed text-[var(--text-primary)]">
                    {match.summary}
                  </p>
                  <p className="leading-relaxed text-[var(--text-secondary)]">
                    <span className="font-medium text-[var(--text-primary)]">
                      Why it matched:
                    </span>{" "}
                    {match.reason}
                  </p>
                </div>

                {match.matchedExcerpts.length > 0 && (
                  <div className="space-y-1">
                    {match.matchedExcerpts.map((snippet, index) => (
                      <blockquote
                        key={`${match.docId}-excerpt-${index}`}
                        className="rounded-lg border-l-2 border-[var(--status-violet)] bg-[var(--bg-surface)] px-3 py-1.5 font-mono text-[11px] leading-relaxed text-[var(--text-secondary)]"
                      >
                        “{snippet}”
                      </blockquote>
                    ))}
                  </div>
                )}
              </article>
            );
          })}
        </div>
      )}

      {Boolean(result.hallucinationsFiltered) &&
        (result.hallucinationsFiltered ?? 0) > 0 && (
          <div className="text-[11px] text-[var(--text-muted)]">
            Citation verifier filtered {result.hallucinationsFiltered}{" "}
            unverified model reference(s) that did not match scanned files.
          </div>
        )}
    </section>
  );
}
