import { AlertCircle, ArrowLeft, RotateCcw } from "lucide-react";
import type {
  StartExecutionPayload,
  SuggestedFolder,
  WorkflowPackage,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  formatConnectivity,
  formatExecutionMode,
  formatReversibility,
} from "@/lib/format";
import { DynamicWorkflowForm } from "./DynamicWorkflowForm";

export interface WorkflowConfigViewProps {
  workflow: WorkflowPackage | null;
  loading: boolean;
  error: string | null;
  suggestedFolders: SuggestedFolder[];
  submitting: boolean;
  submitError: string | null;
  onBack: () => void;
  onSubmit: (payload: StartExecutionPayload) => void;
}

export function WorkflowConfigView({
  workflow,
  loading,
  error,
  suggestedFolders,
  submitting,
  submitError,
  onBack,
  onSubmit,
}: WorkflowConfigViewProps) {
  return (
    <div className="mx-auto max-w-2xl space-y-5 p-6 sm:p-8">
      <Button variant="ghost" size="sm" onClick={onBack} className="-ml-2">
        <ArrowLeft className="h-3.5 w-3.5" />
        Back to Workflows
      </Button>

      {loading && !workflow && (
        <div className="space-y-4">
          <div className="h-28 animate-pulse rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)]" />
          <div className="h-64 animate-pulse rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)]" />
        </div>
      )}

      {error && (
        <div
          role="alert"
          className="flex items-center gap-2 rounded-xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--status-danger-soft)] px-4 py-3 text-xs text-[var(--text-primary)]"
        >
          <AlertCircle className="h-4 w-4 shrink-0 text-[var(--status-danger)]" />
          <span>{error}</span>
        </div>
      )}

      {!loading && !error && !workflow && (
        <div className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-[var(--border-default)] bg-[var(--bg-surface)] px-6 py-14 text-center">
          <AlertCircle className="mb-3 h-7 w-7 text-[var(--text-muted)]" />
          <h2 className="text-sm font-semibold text-[var(--text-primary)]">
            Workflow unavailable
          </h2>
          <p className="mt-1 max-w-sm text-xs text-[var(--text-secondary)]">
            This workflow could not be loaded or is no longer selected. Return
            to the catalogue to pick a workflow.
          </p>
          <Button
            variant="secondary"
            size="sm"
            className="mt-4"
            onClick={onBack}
          >
            <ArrowLeft className="h-3.5 w-3.5" />
            Back to Workflows
          </Button>
        </div>
      )}

      {workflow && (
        <>
          <header className="space-y-3 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-inset)]">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <h1 className="text-lg font-semibold tracking-[-0.01em] text-[var(--text-primary)]">
                  {workflow.name}
                </h1>
                <span className="font-mono text-xs text-[var(--text-muted)]">
                  v{workflow.version}
                </span>
              </div>
              <div className="flex flex-wrap items-center gap-1.5">
                <Badge
                  variant={
                    workflow.executionMode === "DETERMINISTIC"
                      ? "success"
                      : workflow.executionMode === "AI_POWERED"
                        ? "violet"
                        : "accent"
                  }
                >
                  {formatExecutionMode(workflow.executionMode)}
                </Badge>
                <Badge variant="neutral">
                  {formatConnectivity(workflow.connectivity)}
                </Badge>
                {workflow.reversibility === "REVERSIBLE" && (
                  <Badge variant="success">
                    <RotateCcw className="h-3 w-3" />
                    {formatReversibility(workflow.reversibility)}
                  </Badge>
                )}
              </div>
            </div>

            <p className="text-[13px] leading-relaxed text-[var(--text-secondary)]">
              {workflow.description}
            </p>
          </header>

          {submitError && (
            <div
              role="alert"
              className="flex items-center gap-2 rounded-xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--status-danger-soft)] px-4 py-3 text-xs text-[var(--text-primary)]"
            >
              <AlertCircle className="h-4 w-4 shrink-0 text-[var(--status-danger)]" />
              <span>{submitError}</span>
            </div>
          )}

          <DynamicWorkflowForm
            workflow={workflow}
            suggestedFolders={suggestedFolders}
            submitting={submitting}
            onCancel={onBack}
            onSubmit={onSubmit}
          />
        </>
      )}
    </div>
  );
}
