import type {
  ConnectivityRequirement,
  ExecutionMode,
  ExecutionState,
  ReversibilityClass,
} from "@/api/workflowClient";

/**
 * Returns true when a workflow uses an AI model.
 */
export function isAiExecutionMode(mode: ExecutionMode): boolean {
  return mode === "AI_POWERED";
}

/**
 * Maps internal workflow execution modes to user-friendly display labels.
 * Keeps `DETERMINISTIC` and `AI_POWERED` intact in JSON/API contracts while presenting
 * "Rule-Based" and "AI-Powered" in the UI.
 */
export function formatExecutionMode(mode: ExecutionMode): string {
  switch (mode) {
    case "DETERMINISTIC":
      return "Rule-Based";
    case "AI_POWERED":
      return "AI-Powered";
  }
}

export function formatConnectivity(req: ConnectivityRequirement): string {
  switch (req) {
    case "OFFLINE_CAPABLE":
      return "Offline";
    case "ONLINE_REQUIRED":
      return "Online";
    case "EITHER":
      return "Offline / Online";
  }
}

export function formatReversibility(rev: ReversibilityClass): string {
  switch (rev) {
    case "REVERSIBLE":
      return "Undoable";
    case "COMPENSATABLE":
      return "Recoverable";
    case "IRREVERSIBLE":
      return "Read-Only / Final";
  }
}

export function formatExecutionState(state: ExecutionState): string {
  switch (state) {
    case "QUEUED":
      return "Queued";
    case "VALIDATING":
      return "Validating";
    case "AWAITING_PERMISSION":
      return "Needs Permission";
    case "RUNNING":
      return "Running";
    case "AWAITING_APPROVAL":
      return "Awaiting Approval";
    case "PAUSED":
      return "Paused";
    case "COMPENSATING":
      return "Restoring";
    case "SUCCEEDED":
      return "Succeeded";
    case "FAILED":
      return "Failed";
    case "CANCELLED":
      return "Cancelled";
  }
}

export interface WorkflowCategoryMeta {
  slug: string;
  label: string;
  order: number;
}

const WORKFLOW_CATEGORY_CATALOG: Record<string, WorkflowCategoryMeta> = {
  cleanup: { slug: "cleanup", label: "Cleanup", order: 1 },
  documents: { slug: "documents", label: "Documents", order: 2 },
  insights: { slug: "insights", label: "Insights", order: 3 },
  decisions: { slug: "decisions", label: "Decisions", order: 4 },
  finance: { slug: "finance", label: "Finance", order: 5 },
  routines: { slug: "routines", label: "Routines", order: 6 },
  work: { slug: "work", label: "Work", order: 7 },
  research: { slug: "research", label: "Research", order: 8 },
  health: { slug: "health", label: "Health", order: 9 },
};

export function getCategoryOrder(category: string): number {
  const key = category.trim().toLowerCase();
  return WORKFLOW_CATEGORY_CATALOG[key]?.order ?? 99;
}

export function formatCategory(category: string): string {
  const key = category.trim().toLowerCase();
  const known = WORKFLOW_CATEGORY_CATALOG[key];
  if (known) return known.label;
  return category
    .split(/[-_]+/)
    .filter(Boolean)
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1).toLowerCase())
    .join(" ");
}

export function formatOptionLabel(option: string): string {
  switch (option) {
    case "LEAVE_IN_PLACE":
      return "Leave in place";
    case "NEEDS_REVIEW_FOLDER":
      return "Move to /_NeedsReview";
    case "SORT_BY_TYPE":
      return "Sort by file type";
    case "FLAT_1":
      return "Flat (1 folder level)";
    case "NESTED_2":
      return "Balanced Nested (up to 2 levels)";
    case "NESTED_3":
      return "Deep Nested (up to 3 levels)";
    case "30":
      return "30 days (1 month)";
    case "90":
      return "90 days (3 months)";
    case "180":
      return "180 days (6 months)";
    case "365":
      return "365 days (1 year)";
    case "SHOPPING":
      return "Shopping & Purchases";
    case "TRAVEL":
      return "Travel & Stays";
    case "HOUSING":
      return "Housing & Living";
    case "QUOTES_OFFERS":
      return "Quotes & Offers";
    case "CUSTOM":
      return "Custom Decision";
    case "BASIC":
      return "Basic (Clean & Reliable)";
    case "CREATIVE":
      return "Creative (Rich & Visual)";
    default:
      return option
        .split(/[_-]+/)
        .filter(Boolean)
        .map(
          (word) => word.charAt(0).toUpperCase() + word.slice(1).toLowerCase(),
        )
        .join(" ");
  }
}

export function formatBytes(bytes: number | undefined): string {
  if (!bytes || bytes <= 0) return "0 B";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  if (bytes < 1024 * 1024 * 1024) {
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

export function formatRelativeTime(isoDate: string | null | undefined): string {
  if (!isoDate) return "";
  const time = new Date(isoDate).getTime();
  if (Number.isNaN(time)) return "";
  const diffSec = Math.max(0, Math.floor((Date.now() - time) / 1000));
  if (diffSec < 45) return "just now";
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  const diffDays = Math.floor(diffHr / 24);
  return `${diffDays}d ago`;
}

export function formatCapabilityStepLabel(capabilityId: string): string {
  const base = capabilityId.split("@")[0] ?? capabilityId;
  if (base.includes("scan")) return "Scan";
  if (base.includes("inspect")) return "Inspect";
  if (base.includes("hash")) return "Dedupe";
  if (base.includes("plan")) return "Plan";
  if (base.includes("apply")) return "Organize";
  if (base.includes("move")) return "Move";
  if (base.includes("list")) return "Index";
  if (base.includes("extract_text")) return "Read & OCR";
  if (base.includes("llm") || base.includes("model")) return "AI Reason";
  if (base.includes("ui") || base.includes("accessibility"))
    return "Control UI";
  if (base.includes("screenshot")) return "Observe";
  const last = base.split(".").pop() ?? base;
  return formatCategory(last);
}

const CAPABILITY_FRIENDLY_NAMES: Record<string, string> = {
  "native.fs.list": "List Folder Contents",
  "native.fs.scan": "Scan Directory Tree",
  "native.fs.inspect": "Inspect File Metadata & Headers",
  "native.fs.hash": "Compute SHA-256 File Hashes",
  "native.fs.mkdir": "Create Folder",
  "native.fs.move": "Move File",
  "native.fs.rmdir_if_empty": "Remove Empty Folder",
  "native.fs.read_text": "Read Text File",
  "native.fs.write_text": "Write Text File",
  "native.fs.extract_text": "Extract Document & Image Text (OCR)",
  "native.permissions.check": "Check OS Permissions",
  "native.control.acquire": "Acquire Desktop Control Lock",
  "native.control.release": "Release Desktop Control Lock",
  "native.app.list": "List Running Applications",
  "native.app.launch": "Launch Application",
  "native.app.focus": "Focus Application",
  "native.window.list": "List Open Windows",
  "native.window.focused": "Detect Focused Window",
  "native.window.focus": "Focus Window",
  "native.ax.inspect": "Inspect Accessibility Context",
  "native.ax.inspect_tree": "Inspect Accessibility Tree",
  "native.ax.find_elements": "Find UI Elements",
  "native.ax.click": "Click UI Element",
  "native.ax.set_value": "Set UI Field Value",
  "native.ax.read_value": "Read UI Element State",
  "native.screen.capture": "Capture Screen Observation",
  "native.input.mouse_move": "Move Pointer",
  "native.input.mouse_click": "Click Coordinates",
  "native.input.mouse_scroll": "Scroll View",
  "native.input.key_type": "Type Text",
  "native.input.key_combo": "Press Keyboard Shortcut",
  "compute.workspace_organizer.select_hash_candidates":
    "Select Duplicate Candidates",
  "compute.workspace_organizer.plan": "Build Organization Plan",
  "compute.ai_organizer.select_targets": "Apply Ignore Patterns & Select Files",
  "compute.ai_organizer.prepare": "Privacy Shield & AI Catalog",
  "compute.ai_organizer.build_plan": "Compile Verified AI Folder Plan",
  "runtime.organization.apply_plan": "Apply Organization Plan",
  "compute.document_finder.select_targets": "Select Searchable Documents",
  "compute.document_finder.prepare": "Pre-Score & Prepare Excerpts",
  "compute.document_finder.verify": "Verify Document Citations",
  "compute.folder_audit.analyze": "Analyze Health Score & Hygiene",
  "compute.folder_audit.prepare_ai": "Privacy Shield & Audit Digest",
  "compute.folder_audit.verify_ai": "Verify AI Audit Citations",
  "compute.compare.collect_sources": "Privacy Shield & Collect Sources",
  "compute.compare.verify_and_sanitize": "Verify Citations & Sanitize HTML",
  "model.structured_output": "AI Structured Reasoning",
};

/** Maps a technical capability ID (e.g. `native.fs.list@1`) to a readable user-facing label. */
export function formatCapabilityName(capabilityId: string): string {
  const base = capabilityId.split("@")[0] ?? capabilityId;
  const known = CAPABILITY_FRIENDLY_NAMES[base];
  if (known) return known;
  const segments = base.split(".").filter(Boolean);
  const meaningful = segments.slice(-2).join(" ");
  return formatCategory(meaningful || base);
}

/** Converts a snake_case or kebab-case step ID (e.g. `list_entries`) into Title Case. */
export function formatStepName(stepId: string): string {
  return formatCategory(stepId);
}

const CAPABILITY_ID_IN_PARENS = /\s*\(([a-z][a-z0-9_.-]+@\d+)\)/i;

/**
 * Extracts an embedded technical capability ID (like `(native.fs.list@1)`) from an event message
 * or payload so the UI can render a clean human-readable message alongside a friendly capability chip.
 */
export function parseEventCapability(
  message: string,
  payload?: Record<string, unknown>,
): {
  cleanMessage: string;
  capabilityId: string | null;
  capabilityLabel: string | null;
} {
  const match = message.match(CAPABILITY_ID_IN_PARENS);
  const payloadCap =
    typeof payload?.capabilityId === "string" ? payload.capabilityId : null;
  const capabilityId = match?.[1] ?? payloadCap;
  const cleanMessage = match
    ? message.replace(CAPABILITY_ID_IN_PARENS, "")
    : message;
  return {
    cleanMessage,
    capabilityId,
    capabilityLabel: capabilityId ? formatCapabilityName(capabilityId) : null,
  };
}
