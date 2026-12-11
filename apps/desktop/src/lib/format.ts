import type {
  ConnectivityRequirement,
  ExecutionMode,
  ExecutionState,
  ReversibilityClass,
} from "@/api/workflowClient";

/**
 * Maps internal workflow execution modes to user-friendly display labels.
 * Keeps `DETERMINISTIC` intact in JSON/API contracts while presenting "Rule-Based" in UI.
 */
export function formatExecutionMode(mode: ExecutionMode): string {
  switch (mode) {
    case "DETERMINISTIC":
      return "Rule-Based";
    case "AI_POWERED":
      return "AI-Powered";
    case "HYBRID":
      return "Hybrid";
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

export function formatCategory(category: string): string {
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
  if (base.includes("llm") || base.includes("model")) return "AI Reason";
  if (base.includes("ui") || base.includes("accessibility"))
    return "Control UI";
  if (base.includes("screenshot")) return "Observe";
  const last = base.split(".").pop() ?? base;
  return formatCategory(last);
}
