import { Folder, FolderLock, FolderOpen, Play } from "lucide-react";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { isTauriRuntime } from "@/api/backendClient";
import {
  pickDirectory,
  pickFile,
  type InputFieldDefinition,
  type StartExecutionPayload,
  type SuggestedFolder,
  type WorkflowPackage,
} from "@/api/workflowClient";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import {
  Tooltip,
  TooltipContent,
  TooltipProvider,
  TooltipTrigger,
} from "@/components/ui/tooltip";
import { formatOptionLabel } from "@/lib/format";
import { getPlatformInfo } from "@/lib/platform";
import { WizardWorkflowForm } from "./wizard/WizardWorkflowForm";

export interface DynamicWorkflowFormProps {
  workflow: WorkflowPackage;
  suggestedFolders: SuggestedFolder[];
  prefillInputs?: Record<string, unknown> | null;
  submitting: boolean;
  platformHint?: string | null;
  accessibilityGranted?: boolean;
  resolvedTheme?: "dark" | "light";
  onValuesChange?: (values: Record<string, unknown>) => void;
  onCancel: () => void;
  onSubmit: (payload: StartExecutionPayload) => void;
}

function buildInitialValues(
  workflow: WorkflowPackage,
  suggestedFolders: SuggestedFolder[],
  prefillInputs?: Record<string, unknown> | null,
): Record<string, unknown> {
  const initial: Record<string, unknown> = {};
  for (const field of workflow.inputSchema.fields) {
    if (
      prefillInputs &&
      prefillInputs[field.name] !== undefined &&
      prefillInputs[field.name] !== null
    ) {
      initial[field.name] = prefillInputs[field.name];
    } else if (
      field.defaultValue !== undefined &&
      field.defaultValue !== null
    ) {
      initial[field.name] = field.defaultValue;
    } else if (field.type === "BOOLEAN") {
      initial[field.name] = false;
    } else if (field.type === "DIRECTORY" && suggestedFolders.length > 0) {
      initial[field.name] = suggestedFolders[0]?.path ?? "";
    } else if (
      field.type === "SINGLE_SELECT" &&
      field.options &&
      field.options.length > 0
    ) {
      initial[field.name] = field.options[0];
    } else {
      initial[field.name] = "";
    }
  }
  return initial;
}

export function DynamicWorkflowForm({
  workflow,
  suggestedFolders,
  prefillInputs = null,
  submitting,
  platformHint,
  accessibilityGranted,
  resolvedTheme = "dark",
  onValuesChange,
  onCancel,
  onSubmit,
}: DynamicWorkflowFormProps) {
  const tauriAvailable = isTauriRuntime();
  const platform = getPlatformInfo(platformHint);
  const prefillSignature = prefillInputs ? JSON.stringify(prefillInputs) : "";
  const workflowKey = `${workflow.id}@${workflow.version}:${prefillSignature}`;

  // Ephemeral form draft state stays local in useState (Spec 0004).
  const [values, setValues] = useState<Record<string, unknown>>(() =>
    buildInitialValues(workflow, suggestedFolders, prefillInputs),
  );
  const [validationError, setValidationError] = useState<string | null>(null);
  const [browseError, setBrowseError] = useState<string | null>(null);
  const [browsingField, setBrowsingField] = useState<string | null>(null);

  const editedFieldsRef = useRef<Set<string>>(new Set());
  const prevWorkflowKeyRef = useRef<string>(workflowKey);

  // Reset form draft when switching workflows or receiving fresh handoff prefill inputs.
  useEffect(() => {
    if (prevWorkflowKeyRef.current === workflowKey) return;
    prevWorkflowKeyRef.current = workflowKey;
    editedFieldsRef.current = new Set();
    setValues(buildInitialValues(workflow, suggestedFolders, prefillInputs));
    setValidationError(null);
    setBrowseError(null);
    setBrowsingField(null);
  }, [workflowKey, workflow, suggestedFolders, prefillInputs]);

  useEffect(() => {
    onValuesChange?.(values);
  }, [values, onValuesChange]);

  // Backfill untouched empty DIRECTORY fields if suggested folders load asynchronously,
  // without ever overwriting user-typed or Browse-selected paths.
  useEffect(() => {
    const defaultFolder = suggestedFolders[0]?.path;
    if (!defaultFolder) return;

    setValues((prev) => {
      let changed = false;
      const next = { ...prev };
      for (const field of workflow.inputSchema.fields) {
        if (
          field.type === "DIRECTORY" &&
          !editedFieldsRef.current.has(field.name) &&
          (prev[field.name] === undefined || prev[field.name] === "")
        ) {
          next[field.name] = defaultFolder;
          changed = true;
        }
      }
      return changed ? next : prev;
    });
  }, [suggestedFolders, workflow.inputSchema.fields]);

  const updateField = (name: string, value: unknown) => {
    editedFieldsRef.current.add(name);
    setValues((prev) => ({ ...prev, [name]: value }));
  };

  const handleBrowse = async (field: InputFieldDefinition) => {
    if (!tauriAvailable || browsingField !== null) return;
    setBrowseError(null);
    setValidationError(null);
    setBrowsingField(field.name);
    try {
      const currentValue =
        typeof values[field.name] === "string"
          ? (values[field.name] as string)
          : undefined;
      const selected =
        field.type === "DIRECTORY"
          ? await pickDirectory(currentValue)
          : await pickFile(currentValue);
      if (selected !== null) {
        updateField(field.name, selected);
      }
    } catch (err) {
      setBrowseError(
        err instanceof Error
          ? err.message
          : "Could not open the native file browser.",
      );
    } finally {
      setBrowsingField((current) => (current === field.name ? null : current));
    }
  };

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    for (const field of workflow.inputSchema.fields) {
      if (field.required) {
        const val = values[field.name];
        if (
          val === undefined ||
          val === null ||
          (typeof val === "string" && val.trim().length === 0)
        ) {
          setValidationError(`Please provide a value for "${field.label}".`);
          return;
        }
      }
    }
    setValidationError(null);

    const grantedPaths: string[] = [];
    for (const scopeField of workflow.interactionConstraints
      .pathScopeInputFields) {
      const val = values[scopeField];
      if (typeof val === "string" && val.trim().length > 0) {
        grantedPaths.push(val.trim());
      }
    }

    onSubmit({
      workflowId: workflow.id,
      workflowVersion: workflow.version,
      inputs: values,
      grantedScope: {
        allowedAppBundleIds:
          workflow.interactionConstraints.allowedAppBundleIds,
        allowedPaths: grantedPaths,
      },
      allowVisualControl: false,
    });
  };

  if (
    workflow.inputSchema.uiLayout === "WIZARD" &&
    workflow.inputSchema.pages &&
    workflow.inputSchema.pages.length > 0
  ) {
    return (
      <WizardWorkflowForm
        workflow={workflow}
        prefillInputs={prefillInputs}
        submitting={submitting}
        platformHint={platformHint}
        accessibilityGranted={accessibilityGranted}
        resolvedTheme={resolvedTheme}
        onCancel={onCancel}
        onSubmit={onSubmit}
      />
    );
  }

  const isDryRun = values["dryRunOnly"] === true;

  const renderField = (field: InputFieldDefinition) => {
    const val = values[field.name];

    if (field.type === "BOOLEAN") {
      return (
        <div
          key={field.name}
          className="flex items-center justify-between gap-4 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5"
        >
          <div className="min-w-0">
            <label
              htmlFor={`field-${field.name}`}
              className="block cursor-pointer text-xs font-semibold text-[var(--text-primary)]"
            >
              {field.label}
            </label>
            {field.description && (
              <p className="mt-0.5 text-xs text-[var(--text-muted)]">
                {field.description}
              </p>
            )}
          </div>
          <Switch
            id={`field-${field.name}`}
            checked={Boolean(val)}
            onCheckedChange={(checked) => updateField(field.name, checked)}
          />
        </div>
      );
    }

    if (field.type === "SINGLE_SELECT" && field.options) {
      const currentValue =
        typeof val === "string" ? val : (field.options[0] ?? "");
      return (
        <div key={field.name} className="space-y-1.5">
          <label
            htmlFor={`field-${field.name}`}
            className="block text-xs font-semibold text-[var(--text-primary)]"
          >
            {field.label}
            {field.required && (
              <span className="ml-1 text-[var(--status-danger)]">*</span>
            )}
          </label>
          <Select
            value={currentValue}
            onValueChange={(next) => updateField(field.name, next)}
          >
            <SelectTrigger id={`field-${field.name}`}>
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              {field.options.map((option) => (
                <SelectItem key={option} value={option}>
                  {formatOptionLabel(option)}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
          {field.description && (
            <p className="text-xs text-[var(--text-muted)]">
              {field.description}
            </p>
          )}
        </div>
      );
    }

    if (field.type === "DIRECTORY" || field.type === "FILE") {
      const isDirectory = field.type === "DIRECTORY";
      const isScoped =
        isDirectory ||
        workflow.interactionConstraints.pathScopeInputFields.includes(
          field.name,
        );
      const isOpeningThisField = browsingField === field.name;

      return (
        <div key={field.name} className="space-y-2">
          <label
            htmlFor={`field-${field.name}`}
            className="block text-xs font-semibold text-[var(--text-primary)]"
          >
            {field.label}
            {field.required && (
              <span className="ml-1 text-[var(--status-danger)]">*</span>
            )}
          </label>
          <div className="flex items-center gap-2">
            <Input
              id={`field-${field.name}`}
              type="text"
              className="min-w-0 flex-1 font-mono text-xs"
              value={typeof val === "string" ? val : ""}
              placeholder={
                isDirectory
                  ? platform.exampleFolderPath
                  : platform.exampleFilePath
              }
              onChange={(event) => updateField(field.name, event.target.value)}
            />
            {tauriAvailable ? (
              <Button
                type="button"
                variant="secondary"
                disabled={browsingField !== null}
                aria-label={`Browse ${field.label}`}
                className="h-9 shrink-0 px-3"
                onClick={() => void handleBrowse(field)}
              >
                <FolderOpen className="h-3.5 w-3.5" />
                {isOpeningThisField ? "Opening…" : "Browse…"}
              </Button>
            ) : (
              <TooltipProvider delayDuration={200}>
                <Tooltip>
                  <TooltipTrigger asChild>
                    <span
                      className="inline-flex shrink-0 rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]"
                      tabIndex={0}
                      title="Native file picker is available in the desktop app"
                    >
                      <Button
                        type="button"
                        variant="secondary"
                        disabled
                        aria-label={`Browse ${field.label}`}
                        className="h-9 px-3"
                      >
                        <FolderOpen className="h-3.5 w-3.5" />
                        Browse…
                      </Button>
                    </span>
                  </TooltipTrigger>
                  <TooltipContent>
                    Native file picker is available in the desktop app
                  </TooltipContent>
                </Tooltip>
              </TooltipProvider>
            )}
          </div>
          {isDirectory && suggestedFolders.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
              <span className="mr-1 text-xs text-[var(--text-muted)]">
                Quick select:
              </span>
              {suggestedFolders.map((folder) => (
                <button
                  key={folder.path}
                  type="button"
                  onClick={() => updateField(field.name, folder.path)}
                  className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-[var(--border-default)] bg-[var(--bg-input)] px-2.5 py-1 text-xs font-medium text-[var(--text-secondary)] transition-colors hover:border-[var(--border-strong)] hover:bg-[var(--bg-surface-hover)] hover:text-[var(--text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] focus-visible:ring-offset-1 focus-visible:ring-offset-[var(--bg-surface)]"
                >
                  <Folder className="h-3 w-3 text-[var(--text-muted)]" />
                  {folder.label}
                </button>
              ))}
            </div>
          )}
          {isScoped && (
            <div className="flex items-start gap-2 rounded-lg border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-2 text-xs text-[var(--text-secondary)]">
              <FolderLock className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--accent-primary)]" />
              <span>
                <strong className="text-[var(--text-primary)]">
                  Approved Scope:
                </strong>{" "}
                The Rust native layer strictly enforces canonical path
                boundaries{" "}
                {isDirectory ? "inside this folder." : "for this file."}
              </span>
            </div>
          )}
          {field.description && (
            <p className="text-xs text-[var(--text-muted)]">
              {field.description}
            </p>
          )}
        </div>
      );
    }

    if (field.type === "NATURAL_LANGUAGE") {
      const showGoalPresets =
        workflow.id === "ai-folder-organizer" &&
        field.name === "organizationGoal";
      const goalPresets = [
        {
          label: "By Project & Topic",
          value:
            "Group files cleanly by project and topic, separating work, finance, and personal documents.",
        },
        {
          label: "By Year & Category",
          value:
            "Organize into clear category folders with year subfolders for receipts, invoices, and taxes.",
        },
        {
          label: "Work vs Personal",
          value:
            "Split clearly into Work, Personal, Finance, and Media top-level folders with clean subfolders.",
        },
        {
          label: "Minimal (5–6 folders)",
          value:
            "Keep the structure ultra-minimal with at most 5 to 6 clean top-level folders and leave installers untouched.",
        },
      ];

      return (
        <div key={field.name} className="space-y-1.5">
          <label
            htmlFor={`field-${field.name}`}
            className="block text-xs font-semibold text-[var(--text-primary)]"
          >
            {field.label}
            {field.required && (
              <span className="ml-1 text-[var(--status-danger)]">*</span>
            )}
          </label>
          <textarea
            id={`field-${field.name}`}
            rows={3}
            value={typeof val === "string" ? val : ""}
            onChange={(event) => updateField(field.name, event.target.value)}
            className="w-full rounded-lg border border-[var(--border-default)] bg-[var(--bg-input)] px-3 py-2 text-[13px] text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus-visible:border-[var(--accent-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-soft)]"
          />
          {showGoalPresets && (
            <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
              <span className="text-[11px] font-medium text-[var(--text-muted)]">
                Presets:
              </span>
              {goalPresets.map((preset) => (
                <button
                  key={preset.label}
                  type="button"
                  onClick={() => updateField(field.name, preset.value)}
                  className="rounded-full border border-[var(--border-default)] bg-[var(--bg-canvas)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--text-secondary)] transition-colors hover:border-[var(--accent-primary)] hover:text-[var(--text-primary)] cursor-pointer"
                >
                  {preset.label}
                </button>
              ))}
            </div>
          )}
          {field.description && (
            <p className="text-xs text-[var(--text-muted)]">
              {field.description}
            </p>
          )}
        </div>
      );
    }

    return (
      <div key={field.name} className="space-y-1.5">
        <label
          htmlFor={`field-${field.name}`}
          className="block text-xs font-semibold text-[var(--text-primary)]"
        >
          {field.label}
          {field.required && (
            <span className="ml-1 text-[var(--status-danger)]">*</span>
          )}
        </label>
        <Input
          id={`field-${field.name}`}
          type="text"
          value={typeof val === "string" ? val : ""}
          onChange={(event) => updateField(field.name, event.target.value)}
        />
        {field.description && (
          <p className="text-xs text-[var(--text-muted)]">
            {field.description}
          </p>
        )}
      </div>
    );
  };

  const activeError = browseError ?? validationError;

  return (
    <form
      onSubmit={handleSubmit}
      className="space-y-5 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-card)]"
    >
      <div className="space-y-4">
        {workflow.inputSchema.fields.map((field) => renderField(field))}
      </div>

      {activeError && (
        <p
          role="alert"
          className="rounded-lg border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3 py-2 text-xs text-[var(--status-danger)]"
        >
          {activeError}
        </p>
      )}

      <div className="flex items-center justify-end gap-2 border-t border-[var(--border-subtle)] pt-4">
        <Button type="button" variant="secondary" onClick={onCancel}>
          Cancel
        </Button>
        <Button
          type="submit"
          variant="primary"
          disabled={submitting || browsingField !== null}
        >
          <Play className="h-3.5 w-3.5" />
          {submitting
            ? "Starting…"
            : isDryRun
              ? "Preview Plan (Dry Run)"
              : "Run Workflow"}
        </Button>
      </div>
    </form>
  );
}
