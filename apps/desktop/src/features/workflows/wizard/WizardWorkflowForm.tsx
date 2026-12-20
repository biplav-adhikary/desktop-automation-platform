import {
  AlertTriangle,
  AppWindow,
  ArrowLeft,
  ArrowRight,
  Camera,
  Check,
  CheckCircle2,
  FilePlus2,
  FileText,
  Info,
  Loader2,
  Play,
  RefreshCw,
  Settings,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Timer,
  Trash2,
  Volume2,
  VolumeX,
  X,
} from "lucide-react";
import { AnimatePresence, motion } from "motion/react";
import { type FormEvent, useEffect, useMemo, useRef, useState } from "react";
import {
  isTauriRuntime,
  openPermissionSettings,
  type ObservableWindowSummary,
  type WindowSnapshotSummary,
} from "@/api/backendClient";
import {
  pickFile,
  type StartExecutionPayload,
  type WorkflowPackage,
} from "@/api/workflowClient";
import { BlurText } from "@/components/effects/BlurText";
import { SpotlightCard } from "@/components/effects/SpotlightCard";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  useCaptureWindowSnapshotMutation,
  useDeleteWindowSnapshotMutation,
  useObservableWindowsQuery,
} from "@/hooks/queries/useSystemQueries";
import { cn } from "@/lib/cn";
import { getPlatformInfo } from "@/lib/platform";
import { useAppStore } from "@/stores/useAppStore";
import {
  DECISION_CATEGORIES,
  type DecisionCategoryId,
  DecisionCategoryIllustration,
} from "./CategoryIllustrations";

export interface WizardWorkflowFormProps {
  workflow: WorkflowPackage;
  prefillInputs?: Record<string, unknown> | null;
  submitting: boolean;
  platformHint?: string | null;
  accessibilityGranted?: boolean;
  resolvedTheme?: "dark" | "light";
  onCancel: () => void;
  onSubmit: (payload: StartExecutionPayload) => void;
}

const MIN_SOURCES = 2;
const MAX_SOURCES = 8;
const SNAP_DELAY_PRESETS = [2, 3, 5, 8, 10] as const;

function resolveInitialCategory(
  prefill?: Record<string, unknown> | null,
): DecisionCategoryId {
  const raw = prefill?.decisionCategory;
  if (
    typeof raw === "string" &&
    DECISION_CATEGORIES.some((cat) => cat.id === raw)
  ) {
    return raw as DecisionCategoryId;
  }
  return "SHOPPING";
}

function getBasename(filePath: string): string {
  const parts = filePath.split(/[\\/]+/).filter(Boolean);
  return parts[parts.length - 1] ?? filePath;
}

export function WizardWorkflowForm({
  workflow,
  prefillInputs = null,
  submitting,
  platformHint,
  accessibilityGranted,
  resolvedTheme = "dark",
  onCancel,
  onSubmit,
}: WizardWorkflowFormProps) {
  const tauriAvailable = isTauriRuntime();
  const platform = getPlatformInfo(platformHint);
  const supportsLiveWindowObservation = platform.isMac || platform.isWindows;
  const pages = workflow.inputSchema.pages ?? [];

  const snapDelaySeconds = useAppStore((s) => s.snapDelaySeconds);
  const setSnapDelaySeconds = useAppStore((s) => s.setSnapDelaySeconds);
  const snapFeedbackEnabled = useAppStore((s) => s.snapFeedbackEnabled);
  const setSnapFeedbackEnabled = useAppStore((s) => s.setSnapFeedbackEnabled);

  const [stepIndex, setStepIndex] = useState(0);
  const [decisionCategory, setDecisionCategory] = useState<DecisionCategoryId>(
    () => resolveInitialCategory(prefillInputs),
  );
  const [selectedWindowIds, setSelectedWindowIds] = useState<number[]>(() =>
    Array.isArray(prefillInputs?.selectedWindowIds)
      ? (prefillInputs.selectedWindowIds.filter(
          (v): v is number => typeof v === "number",
        ) ?? [])
      : [],
  );
  const [snappedTabs, setSnappedTabs] = useState<WindowSnapshotSummary[]>([]);
  const [attachedFiles, setAttachedFiles] = useState<string[]>(() =>
    Array.isArray(prefillInputs?.attachedFiles)
      ? prefillInputs.attachedFiles.filter(
          (v): v is string => typeof v === "string" && v.trim().length > 0,
        )
      : [],
  );
  const [priorities, setPriorities] = useState<string[]>(() => {
    if (Array.isArray(prefillInputs?.priorities)) {
      return prefillInputs.priorities.filter(
        (v): v is string => typeof v === "string" && v.trim().length > 0,
      );
    }
    const cat = DECISION_CATEGORIES.find(
      (c) => c.id === resolveInitialCategory(prefillInputs),
    );
    return cat ? [...cat.defaultPriorities] : [];
  });
  const [userNotes, setUserNotes] = useState<string>(() =>
    typeof prefillInputs?.userNotes === "string" ? prefillInputs.userNotes : "",
  );
  const [reportStyle, setReportStyle] = useState<"BASIC" | "CREATIVE">(() =>
    prefillInputs?.reportStyle === "CREATIVE" ? "CREATIVE" : "BASIC",
  );
  const [snapCountdown, setSnapCountdown] = useState<number | null>(null);
  const [sourceError, setSourceError] = useState<string | null>(null);
  const [browsingFile, setBrowsingFile] = useState(false);

  const countdownTimerRef = useRef<number | null>(null);

  const windowsQuery = useObservableWindowsQuery(
    tauriAvailable && supportsLiveWindowObservation && stepIndex === 1,
  );
  const captureSnapshotMutation = useCaptureWindowSnapshotMutation();
  const deleteSnapshotMutation = useDeleteWindowSnapshotMutation();

  useEffect(() => {
    return () => {
      if (countdownTimerRef.current !== null) {
        window.clearInterval(countdownTimerRef.current);
      }
    };
  }, []);

  const activeCategoryMeta = useMemo(
    () =>
      DECISION_CATEGORIES.find((cat) => cat.id === decisionCategory) ??
      DECISION_CATEGORIES[0]!,
    [decisionCategory],
  );

  const availableWindows: ObservableWindowSummary[] = windowsQuery.data ?? [];
  const totalSourcesCount =
    selectedWindowIds.length + snappedTabs.length + attachedFiles.length;
  const sourcesValid =
    totalSourcesCount >= MIN_SOURCES && totalSourcesCount <= MAX_SOURCES;

  const handleSelectCategory = (categoryId: DecisionCategoryId) => {
    setDecisionCategory(categoryId);
    const meta = DECISION_CATEGORIES.find((c) => c.id === categoryId);
    if (meta) {
      setPriorities([...meta.defaultPriorities]);
    }
    setSourceError(null);
    setStepIndex(1);
  };

  const toggleWindowSelection = (windowId: number) => {
    setSourceError(null);
    setSelectedWindowIds((prev) =>
      prev.includes(windowId)
        ? prev.filter((id) => id !== windowId)
        : totalSourcesCount < MAX_SOURCES
          ? [...prev, windowId]
          : prev,
    );
  };

  const handleSnapActiveTab = async () => {
    if (
      snapCountdown !== null ||
      captureSnapshotMutation.isPending ||
      totalSourcesCount >= MAX_SOURCES
    ) {
      return;
    }
    setSourceError(null);
    setSnapCountdown(snapDelaySeconds);

    let remaining = snapDelaySeconds;
    countdownTimerRef.current = window.setInterval(() => {
      remaining -= 1;
      if (remaining > 0) {
        setSnapCountdown(remaining);
      } else if (countdownTimerRef.current !== null) {
        window.clearInterval(countdownTimerRef.current);
        countdownTimerRef.current = null;
      }
    }, 1000);

    try {
      const captured = await captureSnapshotMutation.mutateAsync({
        captureFocused: true,
        delayMs: snapDelaySeconds * 1000,
        feedbackEnabled: snapFeedbackEnabled,
      });
      setSnappedTabs((prev) => [...prev, captured]);
    } catch (err) {
      setSourceError(
        err instanceof Error ? err.message : "Could not snap the focused tab.",
      );
    } finally {
      if (countdownTimerRef.current !== null) {
        window.clearInterval(countdownTimerRef.current);
        countdownTimerRef.current = null;
      }
      setSnapCountdown(null);
    }
  };

  const handleRemoveSnappedTab = (snapshotId: string) => {
    setSnappedTabs((prev) =>
      prev.filter((item) => item.snapshotId !== snapshotId),
    );
    if (tauriAvailable) {
      deleteSnapshotMutation.mutate(snapshotId);
    }
  };

  const handleAttachLocalFile = async () => {
    if (!tauriAvailable || browsingFile || totalSourcesCount >= MAX_SOURCES) {
      return;
    }
    setSourceError(null);
    setBrowsingFile(true);
    try {
      const picked = await pickFile();
      if (picked && picked.trim().length > 0) {
        const clean = picked.trim();
        setAttachedFiles((prev) =>
          prev.includes(clean) ? prev : [...prev, clean],
        );
      }
    } catch (err) {
      setSourceError(
        err instanceof Error
          ? err.message
          : "Could not open native file picker.",
      );
    } finally {
      setBrowsingFile(false);
    }
  };

  const handleRemoveAttachedFile = (filePath: string) => {
    setAttachedFiles((prev) => prev.filter((item) => item !== filePath));
  };

  const togglePriority = (priority: string) => {
    setPriorities((prev) =>
      prev.includes(priority)
        ? prev.filter((item) => item !== priority)
        : [...prev, priority],
    );
  };

  const handleNextFromSources = () => {
    if (totalSourcesCount < MIN_SOURCES) {
      setSourceError(
        `Pick at least ${MIN_SOURCES} sources across open windows, snapped tabs, or attached files.`,
      );
      return;
    }
    if (totalSourcesCount > MAX_SOURCES) {
      setSourceError(
        `Select at most ${MAX_SOURCES} sources so the comparison stays fast and legible.`,
      );
      return;
    }
    setSourceError(null);
    setStepIndex(2);
  };

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    if (!sourcesValid) {
      setStepIndex(1);
      setSourceError(
        `Select between ${MIN_SOURCES} and ${MAX_SOURCES} sources to compare.`,
      );
      return;
    }

    const allowedBundles = Array.from(
      new Set(
        availableWindows
          .filter((w) => selectedWindowIds.includes(w.windowId))
          .map((w) => w.bundleId)
          .concat(snappedTabs.map((s) => s.bundleId))
          .filter((b) => Boolean(b && b.trim().length > 0)),
      ),
    );

    onSubmit({
      workflowId: workflow.id,
      inputs: {
        decisionCategory,
        selectedWindowIds,
        snappedSnapshotIds: snappedTabs.map((s) => s.snapshotId),
        attachedFiles,
        priorities,
        userNotes: userNotes.trim(),
        reportStyle,
        themeMode: resolvedTheme === "light" ? "LIGHT" : "DARK",
      },
      grantedScope: {
        allowedAppBundleIds: allowedBundles,
        allowedPaths: attachedFiles,
      },
      allowVisualControl: false,
    });
  };

  const currentPage = pages[stepIndex] ?? {
    id: `step-${stepIndex}`,
    title: "Configure Comparison",
    subtitle: "",
    fieldNames: [],
  };

  return (
    <form
      onSubmit={handleSubmit}
      className="space-y-5 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)] sm:p-6"
    >
      {/* 3-Step Wizard Progress Header */}
      <div className="space-y-3 border-b border-[var(--border-subtle)] pb-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            {[
              { idx: 0, label: "1. Category" },
              { idx: 1, label: "2. Sources" },
              { idx: 2, label: "3. Style & Run" },
            ].map((step) => {
              const isCurrent = stepIndex === step.idx;
              const isDone = stepIndex > step.idx;
              return (
                <button
                  key={step.idx}
                  type="button"
                  disabled={step.idx === 2 && !sourcesValid}
                  onClick={() => setStepIndex(step.idx)}
                  className={cn(
                    "inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-medium transition-colors",
                    isCurrent
                      ? "border-[var(--accent-primary)] bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]"
                      : isDone
                        ? "border-[var(--status-success-border)] bg-[var(--status-success-soft)] text-[var(--status-success)]"
                        : "border-[var(--border-default)] bg-[var(--bg-elevated)] text-[var(--text-muted)] disabled:opacity-50",
                  )}
                >
                  {isDone && <Check className="h-3 w-3" />}
                  {step.label}
                </button>
              );
            })}
          </div>

          <Badge
            variant={
              sourcesValid
                ? "success"
                : totalSourcesCount > 0
                  ? "info"
                  : "neutral"
            }
          >
            {totalSourcesCount} / {MAX_SOURCES} sources selected
          </Badge>
        </div>

        <div>
          <h2 className="text-base font-semibold text-[var(--text-primary)]">
            {stepIndex === 0 ? (
              <BlurText text={currentPage.title} accentFromWord={3} />
            ) : (
              currentPage.title
            )}
          </h2>
          {currentPage.subtitle && (
            <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
              {currentPage.subtitle}
            </p>
          )}
        </div>
      </div>

      {/* Animated Page Body */}
      <AnimatePresence mode="wait">
        {stepIndex === 0 && (
          <motion.div
            key="wizard-page-0"
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -6 }}
            transition={{ duration: 0.16 }}
            className="grid gap-3 sm:grid-cols-2"
          >
            {DECISION_CATEGORIES.map((category) => {
              const selected = decisionCategory === category.id;
              return (
                <button
                  key={category.id}
                  type="button"
                  onClick={() => handleSelectCategory(category.id)}
                  className={cn(
                    "text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] rounded-2xl",
                    category.id === "CUSTOM" && "sm:col-span-2",
                  )}
                >
                  <SpotlightCard
                    className={cn(
                      "flex h-full items-center gap-3.5 p-4 transition-all hover:border-[var(--border-strong)]",
                      selected &&
                        "border-[var(--accent-primary)] bg-[var(--accent-soft)]",
                    )}
                  >
                    <DecisionCategoryIllustration categoryId={category.id} />
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-sm font-semibold text-[var(--text-primary)]">
                          {category.title}
                        </span>
                        {selected && <Badge variant="info">Selected</Badge>}
                      </div>
                      <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
                        {category.subtitle}
                      </p>
                      <p className="mt-1 text-[11px] text-[var(--text-muted)]">
                        {category.examples}
                      </p>
                    </div>
                  </SpotlightCard>
                </button>
              );
            })}
          </motion.div>
        )}

        {stepIndex === 1 && (
          <motion.div
            key="wizard-page-1"
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -6 }}
            transition={{ duration: 0.16 }}
            className="space-y-4"
          >
            {/* Prominent Privacy / Banking Safety Warning */}
            <div
              role="note"
              className="flex items-start gap-2.5 rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] p-3.5 text-xs"
            >
              <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-warning)]" />
              <div>
                <div className="font-semibold text-[var(--status-warning)]">
                  Never share banking, payment, checkout, or password-manager
                  screens.
                </div>
                <p className="mt-0.5 text-[var(--text-secondary)]">
                  Password managers and secure password fields are blocked
                  automatically, and Privacy Shield scrubs keys/cards/emails
                  locally — but avoid selecting financial or checkout screens.
                </p>
              </div>
            </div>

            {/* Platform Gracefulness & Accessibility Notice */}
            {!supportsLiveWindowObservation && (
              <div className="flex items-start gap-2.5 rounded-xl border border-[var(--status-info-border)] bg-[var(--status-info-soft)] p-3.5 text-xs">
                <Info className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-info)]" />
                <div>
                  <div className="font-semibold text-[var(--status-info)]">
                    Live window observation is available on macOS &amp; Windows
                  </div>
                  <p className="mt-0.5 text-[var(--text-secondary)]">
                    Window &amp; tab Accessibility capture requires macOS or
                    Windows. You can still compare 2–8 local PDFs, quotes, or
                    text files below!
                  </p>
                </div>
              </div>
            )}

            {platform.isMac && accessibilityGranted === false && (
              <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] p-3.5 text-xs">
                <div className="flex items-start gap-2.5">
                  <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--status-warning)]" />
                  <div>
                    <div className="font-semibold text-[var(--status-warning)]">
                      macOS Accessibility Permission Needed
                    </div>
                    <p className="mt-0.5 text-[var(--text-secondary)]">
                      Grant read-only Accessibility access so we can inspect
                      selected browser tabs and open windows.
                    </p>
                  </div>
                </div>
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  onClick={() => void openPermissionSettings("accessibility")}
                >
                  <Settings className="h-3.5 w-3.5" />
                  Open Settings
                </Button>
              </div>
            )}

            {/* Section A: Snap Active Tab Tray (for single-window multi-tab browsers) */}
            {supportsLiveWindowObservation && (
              <section className="space-y-2.5 rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)] p-3.5">
                <div className="flex flex-wrap items-start justify-between gap-2.5">
                  <div className="min-w-0 flex-1">
                    <h3 className="text-xs font-semibold text-[var(--text-primary)]">
                      Snap Active Tab or Window
                    </h3>
                    <p className="text-[11px] text-[var(--text-secondary)]">
                      Ideal for comparing multiple tabs in{" "}
                      {platform.isWindows
                        ? "Edge, Chrome, or Firefox"
                        : "Safari, Chrome, or Arc"}
                      : click Snap, switch to your tab during the{" "}
                      {snapDelaySeconds}s countdown, and repeat.
                    </p>
                  </div>
                  <div className="flex flex-wrap items-center gap-1.5">
                    <div
                      role="group"
                      aria-label="Capture delay timer"
                      className="inline-flex items-center gap-0.5 rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] p-0.5"
                    >
                      <Timer className="mx-1 h-3 w-3 shrink-0 text-[var(--text-muted)]" />
                      {SNAP_DELAY_PRESETS.map((secs) => {
                        const active = snapDelaySeconds === secs;
                        return (
                          <button
                            key={secs}
                            type="button"
                            disabled={
                              snapCountdown !== null ||
                              captureSnapshotMutation.isPending
                            }
                            onClick={() => setSnapDelaySeconds(secs)}
                            className={cn(
                              "rounded-md px-1.5 py-0.5 text-[11px] font-medium tabular-nums transition-colors cursor-pointer disabled:opacity-50",
                              active
                                ? "bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]"
                                : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]",
                            )}
                          >
                            {secs}s
                          </button>
                        );
                      })}
                    </div>

                    <button
                      type="button"
                      aria-label="Toggle capture feedback sound and flash"
                      aria-pressed={snapFeedbackEnabled}
                      title={
                        snapFeedbackEnabled
                          ? "Capture feedback on (shutter sound & screen-edge flash)"
                          : "Capture feedback muted"
                      }
                      disabled={
                        snapCountdown !== null ||
                        captureSnapshotMutation.isPending
                      }
                      onClick={() =>
                        setSnapFeedbackEnabled(!snapFeedbackEnabled)
                      }
                      className={cn(
                        "inline-flex h-8 w-8 items-center justify-center rounded-lg border transition-colors cursor-pointer disabled:opacity-50",
                        snapFeedbackEnabled
                          ? "border-[var(--border-default)] bg-[var(--bg-surface)] text-[var(--text-primary)] hover:border-[var(--border-strong)]"
                          : "border-[var(--border-subtle)] bg-[var(--bg-canvas)] text-[var(--text-muted)] hover:text-[var(--text-secondary)]",
                      )}
                    >
                      {snapFeedbackEnabled ? (
                        <Volume2 className="h-3.5 w-3.5" />
                      ) : (
                        <VolumeX className="h-3.5 w-3.5" />
                      )}
                    </button>

                    <Button
                      type="button"
                      size="sm"
                      variant="secondary"
                      disabled={
                        !tauriAvailable ||
                        snapCountdown !== null ||
                        captureSnapshotMutation.isPending ||
                        totalSourcesCount >= MAX_SOURCES
                      }
                      onClick={() => void handleSnapActiveTab()}
                    >
                      {snapCountdown !== null ? (
                        <>
                          <Loader2 className="h-3.5 w-3.5 animate-spin" />
                          Switch to tab ({snapCountdown}s)…
                        </>
                      ) : captureSnapshotMutation.isPending ? (
                        <>
                          <Loader2 className="h-3.5 w-3.5 animate-spin" />
                          Reading tab…
                        </>
                      ) : (
                        <>
                          <Camera className="h-3.5 w-3.5" />
                          Snap Active Tab
                        </>
                      )}
                    </Button>
                  </div>
                </div>

                {snappedTabs.length > 0 && (
                  <ul className="space-y-1.5">
                    {snappedTabs.map((snap) => (
                      <li
                        key={snap.snapshotId}
                        className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-2 text-xs"
                      >
                        <div className="min-w-0 flex-1">
                          <div className="flex items-center gap-1.5 font-medium text-[var(--text-primary)]">
                            <span className="truncate">{snap.windowTitle}</span>
                            <Badge variant="neutral">{snap.appName}</Badge>
                          </div>
                          <div className="mt-1 flex flex-wrap items-center gap-1.5 text-[11px] text-[var(--text-muted)]">
                            <span>{snap.charCount.toLocaleString()} chars</span>
                            {snap.redactedItemCount > 0 && (
                              <Badge variant="success">
                                <ShieldCheck className="h-2.5 w-2.5" />
                                {snap.redactedItemCount} scrubbed
                              </Badge>
                            )}
                            {snap.sparseTextWarning && (
                              <Badge variant="warning">Sparse AX text</Badge>
                            )}
                            {snap.sensitiveWarning && (
                              <Badge variant="warning">
                                Sensitive screen title
                              </Badge>
                            )}
                          </div>
                        </div>
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          aria-label={`Remove snapshot ${snap.windowTitle}`}
                          onClick={() =>
                            handleRemoveSnappedTab(snap.snapshotId)
                          }
                        >
                          <Trash2 className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                        </Button>
                      </li>
                    ))}
                  </ul>
                )}
              </section>
            )}

            {/* Section B: Live Open Desktop Windows */}
            {supportsLiveWindowObservation && (
              <section className="space-y-2 rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)] p-3.5">
                <div className="flex items-center justify-between">
                  <div>
                    <h3 className="text-xs font-semibold text-[var(--text-primary)]">
                      Open Desktop Windows
                    </h3>
                    <p className="text-[11px] text-[var(--text-secondary)]">
                      Select multiple visible app or browser windows directly.
                    </p>
                  </div>
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    disabled={!tauriAvailable || windowsQuery.isFetching}
                    onClick={() => void windowsQuery.refetch()}
                  >
                    <RefreshCw
                      className={cn(
                        "h-3.5 w-3.5",
                        windowsQuery.isFetching && "animate-spin",
                      )}
                    />
                    Refresh
                  </Button>
                </div>

                {windowsQuery.isError && (
                  <p className="text-xs text-[var(--status-danger)]">
                    {windowsQuery.error instanceof Error
                      ? windowsQuery.error.message
                      : "Could not list open windows."}
                  </p>
                )}

                {availableWindows.length === 0 && !windowsQuery.isFetching ? (
                  <p className="py-2 text-xs text-[var(--text-muted)]">
                    No other visible desktop windows detected right now.
                  </p>
                ) : (
                  <div className="max-h-48 space-y-1.5 overflow-y-auto pr-1">
                    {availableWindows.map((win) => {
                      const checked = selectedWindowIds.includes(win.windowId);
                      return (
                        <label
                          key={win.windowId}
                          className={cn(
                            "flex cursor-pointer items-center justify-between gap-2 rounded-lg border px-3 py-2 text-xs transition-colors",
                            checked
                              ? "border-[var(--accent-primary)] bg-[var(--accent-soft)]"
                              : "border-[var(--border-subtle)] bg-[var(--bg-surface)] hover:border-[var(--border-strong)]",
                          )}
                        >
                          <div className="flex min-w-0 items-center gap-2.5">
                            <input
                              type="checkbox"
                              checked={checked}
                              onChange={() =>
                                toggleWindowSelection(win.windowId)
                              }
                              className="h-3.5 w-3.5 accent-[var(--accent-primary)]"
                            />
                            <AppWindow className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                            <div className="min-w-0">
                              <div className="truncate font-medium text-[var(--text-primary)]">
                                {win.title || win.appName}
                              </div>
                              <div className="text-[11px] text-[var(--text-muted)]">
                                {win.appName}
                              </div>
                            </div>
                          </div>
                          {win.sensitiveWarning && (
                            <Badge
                              variant="warning"
                              title={win.sensitiveReason ?? undefined}
                            >
                              <AlertTriangle className="h-2.5 w-2.5" />
                              Sensitive Title
                            </Badge>
                          )}
                        </label>
                      );
                    })}
                  </div>
                )}
              </section>
            )}

            {/* Section C: Optional Attached Local Files */}
            <section className="space-y-2 rounded-xl border border-[var(--border-default)] bg-[var(--bg-canvas)] p-3.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h3 className="text-xs font-semibold text-[var(--text-primary)]">
                    Local Files &amp; PDFs (Optional)
                  </h3>
                  <p className="text-[11px] text-[var(--text-secondary)]">
                    Compare PDF quotes, itineraries, or docs alongside tabs (or
                    standalone).
                  </p>
                </div>
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  disabled={
                    !tauriAvailable ||
                    browsingFile ||
                    totalSourcesCount >= MAX_SOURCES
                  }
                  onClick={() => void handleAttachLocalFile()}
                >
                  <FilePlus2 className="h-3.5 w-3.5" />
                  {browsingFile ? "Selecting…" : "Attach File"}
                </Button>
              </div>

              {attachedFiles.length > 0 && (
                <div className="flex flex-wrap gap-1.5">
                  {attachedFiles.map((filePath) => (
                    <span
                      key={filePath}
                      title={filePath}
                      className="inline-flex items-center gap-1.5 rounded-full border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 py-1 text-xs text-[var(--text-primary)]"
                    >
                      <FileText className="h-3 w-3 text-[var(--text-muted)]" />
                      <span className="max-w-[200px] truncate">
                        {getBasename(filePath)}
                      </span>
                      <button
                        type="button"
                        aria-label={`Remove ${getBasename(filePath)}`}
                        onClick={() => handleRemoveAttachedFile(filePath)}
                        className="rounded-full p-0.5 text-[var(--text-muted)] hover:text-[var(--text-primary)]"
                      >
                        <X className="h-3 w-3" />
                      </button>
                    </span>
                  ))}
                </div>
              )}
            </section>
          </motion.div>
        )}

        {stepIndex === 2 && (
          <motion.div
            key="wizard-page-2"
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -6 }}
            transition={{ duration: 0.16 }}
            className="space-y-4"
          >
            {/* Priority Chips */}
            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium text-[var(--text-primary)]">
                  Priorities for {activeCategoryMeta.title}
                </span>
                <span className="text-[11px] text-[var(--text-muted)]">
                  Tap to emphasize what matters most
                </span>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {activeCategoryMeta.suggestedPriorities.map((priority) => {
                  const active = priorities.includes(priority);
                  return (
                    <button
                      key={priority}
                      type="button"
                      onClick={() => togglePriority(priority)}
                      className={cn(
                        "inline-flex items-center gap-1 rounded-full border px-3 py-1.5 text-xs font-medium transition-colors",
                        active
                          ? "border-[var(--accent-primary)] bg-[var(--accent-soft)] text-[var(--accent-primary-hover)]"
                          : "border-[var(--border-default)] bg-[var(--bg-elevated)] text-[var(--text-secondary)] hover:border-[var(--border-strong)]",
                      )}
                    >
                      {active && <CheckCircle2 className="h-3 w-3" />}
                      {priority}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Optional Notes */}
            <div className="space-y-1.5">
              <label
                htmlFor="compare-user-notes"
                className="text-xs font-medium text-[var(--text-primary)]"
              >
                Notes, Budget Ceiling or Specific Questions (Optional)
              </label>
              <textarea
                id="compare-user-notes"
                rows={3}
                value={userNotes}
                onChange={(e) => setUserNotes(e.target.value)}
                placeholder="e.g., Stay under $1,800, prefer 16GB+ RAM and lightweight portability, flag any hidden restocking or subscription fees."
                className="w-full rounded-xl border border-[var(--border-default)] bg-[var(--bg-elevated)] p-3 text-xs text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]"
              />
            </div>

            {/* Report Style Selector */}
            <div className="space-y-2">
              <div className="text-xs font-medium text-[var(--text-primary)]">
                Report Style
              </div>
              <div className="grid gap-2.5 sm:grid-cols-2">
                <button
                  type="button"
                  onClick={() => setReportStyle("BASIC")}
                  className={cn(
                    "rounded-xl border p-3.5 text-left transition-colors",
                    reportStyle === "BASIC"
                      ? "border-[var(--accent-primary)] bg-[var(--accent-soft)]"
                      : "border-[var(--border-default)] bg-[var(--bg-elevated)] hover:border-[var(--border-strong)]",
                  )}
                >
                  <div className="flex items-center justify-between">
                    <span className="text-xs font-semibold text-[var(--text-primary)]">
                      Basic · Clean &amp; Reliable
                    </span>
                    {reportStyle === "BASIC" && (
                      <Badge variant="info">Default</Badge>
                    )}
                  </div>
                  <p className="mt-1 text-[11px] leading-relaxed text-[var(--text-secondary)]">
                    Structured table, clear verdict, and key differences. Most
                    reliable across smaller and local models.
                  </p>
                </button>

                <button
                  type="button"
                  onClick={() => setReportStyle("CREATIVE")}
                  className={cn(
                    "rounded-xl border p-3.5 text-left transition-colors",
                    reportStyle === "CREATIVE"
                      ? "border-[var(--status-violet-border)] bg-[var(--status-violet-soft)]"
                      : "border-[var(--border-default)] bg-[var(--bg-elevated)] hover:border-[var(--border-strong)]",
                  )}
                >
                  <div className="flex items-center justify-between">
                    <span className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--text-primary)]">
                      <Sparkles className="h-3.5 w-3.5 text-[var(--status-violet)]" />
                      Creative · Rich &amp; Visual
                    </span>
                    {reportStyle === "CREATIVE" && (
                      <Badge variant="violet">Selected</Badge>
                    )}
                  </div>
                  <p className="mt-1 text-[11px] leading-relaxed text-[var(--text-secondary)]">
                    Magazine/dashboard visual cards, CSS comparison bars &amp;
                    callouts. Best with larger cloud models; smaller/local
                    models may break layout.
                  </p>
                </button>
              </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      {sourceError && (
        <div
          role="alert"
          className="rounded-xl border border-[color-mix(in_srgb,var(--status-danger)_32%,transparent)] bg-[var(--status-danger-soft)] px-3.5 py-2.5 text-xs text-[var(--text-primary)]"
        >
          {sourceError}
        </div>
      )}

      {/* Wizard Footer Controls */}
      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--border-subtle)] pt-4">
        {stepIndex === 0 ? (
          <Button type="button" variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
        ) : (
          <Button
            type="button"
            variant="ghost"
            onClick={() => {
              setSourceError(null);
              setStepIndex((prev) => Math.max(0, prev - 1));
            }}
          >
            <ArrowLeft className="h-3.5 w-3.5" />
            Back
          </Button>
        )}

        <div className="flex items-center gap-2">
          {stepIndex === 0 && (
            <Button
              type="button"
              variant="primary"
              onClick={() => setStepIndex(1)}
            >
              Continue
              <ArrowRight className="h-3.5 w-3.5" />
            </Button>
          )}
          {stepIndex === 1 && (
            <Button
              type="button"
              variant="primary"
              disabled={!sourcesValid}
              onClick={handleNextFromSources}
            >
              Next: Priorities
              <ArrowRight className="h-3.5 w-3.5" />
            </Button>
          )}
          {stepIndex === 2 && (
            <Button type="submit" variant="primary" disabled={submitting}>
              <Play className="h-3.5 w-3.5" />
              {submitting
                ? "Comparing Sources…"
                : `Compare ${totalSourcesCount} Sources`}
            </Button>
          )}
        </div>
      </div>
    </form>
  );
}
