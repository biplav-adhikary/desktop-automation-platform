import { invoke } from "@tauri-apps/api/core";

export type ExecutionMode = "DETERMINISTIC" | "AI_POWERED";
export type ConnectivityRequirement =
  "OFFLINE_CAPABLE" | "ONLINE_REQUIRED" | "EITHER";
export type ReversibilityClass =
  "REVERSIBLE" | "COMPENSATABLE" | "IRREVERSIBLE";

export type ExecutionState =
  | "QUEUED"
  | "VALIDATING"
  | "AWAITING_PERMISSION"
  | "RUNNING"
  | "AWAITING_APPROVAL"
  | "PAUSED"
  | "COMPENSATING"
  | "SUCCEEDED"
  | "FAILED"
  | "CANCELLED";

export type InputFieldType =
  | "TEXT"
  | "NATURAL_LANGUAGE"
  | "DIRECTORY"
  | "FILE"
  | "FILE_LIST"
  | "BOOLEAN"
  | "SINGLE_SELECT"
  | "MULTI_SELECT"
  | "CARD_SELECT"
  | "WINDOW_SOURCES"
  | "DATE_RANGE";

export interface InputPageDefinition {
  id: string;
  title: string;
  subtitle?: string;
  fieldNames: string[];
}

export interface InputFieldDefinition {
  name: string;
  label: string;
  type: InputFieldType;
  required: boolean;
  defaultValue?: unknown;
  options?: string[];
  description?: string;
}

export interface WorkflowSummary {
  id: string;
  version: string;
  name: string;
  description: string;
  category: string;
  executionMode: ExecutionMode;
  connectivity: ConnectivityRequirement;
  reversibility: ReversibilityClass;
  requiredCapabilities: string[];
}

export interface WorkflowPackage extends WorkflowSummary {
  schemaVersion: string;
  inputSchema: {
    fields: InputFieldDefinition[];
    uiLayout?: "FORM" | "WIZARD" | string;
    pages?: InputPageDefinition[];
  };
  interactionConstraints: {
    allowedStrategies: string[];
    allowVisualControl: boolean;
    pathScopeInputFields: string[];
    allowedAppBundleIds: string[];
  };
}

export interface ComparisonSourceMeta {
  sourceId: string;
  sourceType: "SNAPPED_TAB" | "OPEN_WINDOW" | "LOCAL_FILE" | string;
  appName: string;
  bundleId: string;
  title: string;
  charCount: number;
  redactedItemCount: number;
  sparseTextWarning: boolean;
  sensitiveWarning: boolean;
  sensitiveReason?: string | null;
}

export interface ReportConversationTurn {
  turnId: string;
  role: "user" | "assistant";
  message: string;
  timestamp: string;
  suggestions?: string[];
}

export interface ReportRevision {
  revisionNumber: number;
  prompt?: string | null;
  title: string;
  verdictSummary: string;
  sanitizedHtml: string;
  fallbackHtmlUsed: boolean;
  citedSourceIds: string[];
  warnings: string[];
  suggestions: string[];
  createdAt?: string | null;
  modelId?: string | null;
  latencyMs?: number | null;
}

export interface ComparisonReport {
  verified: boolean;
  reportId: string;
  decisionCategory: string;
  reportStyle: "BASIC" | "CREATIVE" | string;
  themeMode: "DARK" | "LIGHT" | string;
  title: string;
  verdictSummary: string;
  sanitizedHtml: string;
  fallbackHtmlUsed: boolean;
  sanitizedElementsStripped: number;
  citedSourceIds: string[];
  droppedInvalidCitations: number;
  totalRedactedItems: number;
  sources: ComparisonSourceMeta[];
  warnings: string[];
  conversation: ReportConversationTurn[];
  suggestions: string[];
  revisions?: ReportRevision[];
  turnCount: number;
  maxTurns: number;
  providerId?: string | null;
  modelId?: string | null;
  locality?: "CLOUD" | "LOCAL" | string | null;
  inputTokens?: number | null;
  outputTokens?: number | null;
  latencyMs?: number | null;
}

export interface FileTag {
  tag?: string;
  name?: string;
  source: string;
  confidence?: number;
  score?: number;
  detail?: string;
}

export interface PlannedFileOperation {
  opId: string;
  sourcePath: string;
  fileName: string;
  proposedDestinationPath: string;
  assignedCategory: string;
  action: "MOVE" | "QUARANTINE_DUPLICATE" | "SKIP";
  confidence: "HIGH" | "MEDIUM" | "LOW";
  tags: FileTag[];
  duplicateOf?: string | null;
  sizeBytes: number;
  reason: string;
  targetFileName?: string | null;
  redactedForAi?: boolean;
}

export interface ProposedFolderNode {
  category: string;
  folderPath: string;
  fileCount: number;
  totalBytes: number;
  opIds: string[];
  description?: string | null;
}

export interface PlanDiffSummary {
  foldersAdded: number;
  foldersRemoved: number;
  filesReassigned: number;
  filesRenamed: number;
  changedOpIds: string[];
  summaryText: string;
}

export interface PlanConversationTurn {
  turnId: string;
  role: "user" | "assistant";
  message: string;
  timestamp: string;
  diffSummary?: PlanDiffSummary | null;
  suggestions?: string[];
}

export interface PlanRefinementResponse {
  executionId: string;
  approvalId: string;
  plan: OrganizationPlan;
  conversation: PlanConversationTurn[];
  suggestions: string[];
  diff?: PlanDiffSummary | null;
  turnCount: number;
  maxTurns: number;
}

export interface OrganizationPlan {
  planId: string;
  rootDirectory: string;
  defaultLowConfidenceAction: string;
  summary: {
    totalScanned?: number;
    totalFilesAnalyzed?: number;
    regularFilesAnalyzed?: number;
    plannedMoves?: number;
    filesToMove?: number;
    plannedMkdirs?: number;
    proposedFolderCount?: number;
    duplicatesDetected?: number;
    duplicateCount?: number;
    reclaimableDuplicateBytes?: number;
    duplicateBytesReclaimable?: number;
    lowConfidenceCount?: number;
    skippedActiveDownloads?: number;
    ignoredCount?: number;
    redactedForAiCount?: number;
    renamedCount?: number;
    allowAiRenaming?: boolean;
    plannerMode?: string;
    warningsCount?: number;
  };
  directoriesToCreate: string[];
  operations: PlannedFileOperation[];
  lowConfidenceItems: PlannedFileOperation[];
  proposedTree: ProposedFolderNode[];
  skipped: Array<{
    path?: string;
    fileName?: string;
    relativePath?: string;
    matchedPattern?: string;
    reasonCode?: string;
    reasonText?: string;
  }>;
  warnings: Array<{
    path?: string;
    fileName?: string;
    code?: string;
    message?: string;
  }>;
}

export interface ExecutionApprovalRecord {
  id: string;
  profileId: string;
  executionId: string;
  stepId: string;
  status: "PENDING" | "APPROVED" | "REJECTED";
  prompt: string;
  impact?: {
    plan?: OrganizationPlan;
    refinable?: boolean;
    conversation?: PlanConversationTurn[];
    suggestions?: string[];
    lastDiff?: PlanDiffSummary;
    turnCount?: number;
    maxTurns?: number;
    [key: string]: unknown;
  };
  decisionNote?: string | null;
  createdAt: string;
  decidedAt?: string | null;
}

export interface DocumentMatch {
  rank: number;
  docId: string;
  path: string;
  relativePath: string;
  fileName: string;
  sizeBytes: number;
  modifiedEpochMs?: number;
  mimeType: string;
  extractionMethod: string;
  relevanceScore: number;
  confidence: "HIGH" | "MEDIUM" | "LOW";
  summary: string;
  reason: string;
  matchedExcerpts: string[];
}

export interface DocumentSearchResult {
  verified: boolean;
  query: string;
  rootDirectory: string;
  totalScanned: number;
  candidatesEvaluated: number;
  hallucinationsFiltered?: number;
  providerId?: string | null;
  modelId?: string | null;
  locality?: "CLOUD" | "LOCAL" | null;
  inputTokens?: number | null;
  outputTokens?: number | null;
  latencyMs?: number | null;
  matches: DocumentMatch[];
  warnings?: Array<{
    path?: string;
    code?: string;
    message?: string;
  }>;
}

export interface FolderAuditHealthDeduction {
  code: string;
  points: number;
  summary: string;
}

export interface FolderAuditHealth {
  score: number;
  grade: "HEALTHY" | "NEEDS_CLEANUP" | "CLUTTERED" | "HIGH_WASTE" | string;
  headline: string;
  deductions: FolderAuditHealthDeduction[];
}

export interface FolderAuditSummary {
  totalEntries: number;
  regularFiles: number;
  subfolders: number;
  totalBytes: number;
  reclaimableBytes: number;
  duplicateFilesCount: number;
  duplicateWastedBytes: number;
  staleFilesCount: number;
  staleBytes: number;
  hygieneAlertsCount: number;
  highSeverityAlertsCount: number;
  versionSprawlGroupsCount: number;
}

export interface FolderAuditCategoryItem {
  category: string;
  fileCount: number;
  totalBytes: number;
  percentOfBytes: number;
}

export interface FolderAuditLargestFile {
  path: string;
  relativePath: string;
  name: string;
  category: string;
  sizeBytes: number;
  percentOfBytes: number;
  ageDays: number;
}

export interface FolderAuditSubfolderItem {
  relativePath: string;
  fileCount: number;
  totalBytes: number;
  percentOfBytes: number;
}

export interface FolderAuditAgeBucket {
  bucket: string;
  label: string;
  fileCount: number;
  totalBytes: number;
}

export interface FolderAuditDuplicateCluster {
  sha256Prefix: string;
  canonicalPath: string;
  canonicalName: string;
  duplicatePaths: string[];
  fileSizeBytes: number;
  wastedBytes: number;
}

export interface FolderAuditFinding {
  id: string;
  severity: "HIGH" | "MEDIUM" | "INFO" | string;
  code: string;
  title: string;
  detail: string;
  paths: string[];
}

export interface FolderAuditVersionSprawlFile {
  path: string;
  relativePath: string;
  name: string;
  sizeBytes: number;
  ageDays: number;
}

export interface FolderAuditVersionSprawlGroup {
  baseStem: string;
  files: FolderAuditVersionSprawlFile[];
}

export interface FolderAuditRecommendation {
  id: string;
  priority: "HIGH" | "MEDIUM" | "INFO" | string;
  title: string;
  impactSummary: string;
  actionType: "HANDOFF_WORKFLOW" | "INSPECT_TAB" | string;
  targetWorkflowId?: string | null;
  prefillInputs?: Record<string, unknown> | null;
}

export interface FolderAuditFileItem {
  path: string;
  relativePath: string;
  name: string;
  category: string;
  sizeBytes: number;
  ageDays: number;
  isDuplicate: boolean;
  hasAlert: boolean;
}

export interface FolderAuditReport {
  reportId: string;
  rootDirectory: string;
  scannedAt: string;
  staleThresholdDays: number;
  scanTruncated: boolean;
  filesTruncated: boolean;
  health: FolderAuditHealth;
  summary: FolderAuditSummary;
  categoryBreakdown: FolderAuditCategoryItem[];
  largestFiles: FolderAuditLargestFile[];
  subfolderRollup: FolderAuditSubfolderItem[];
  ageDistribution: FolderAuditAgeBucket[];
  duplicateClusters: FolderAuditDuplicateCluster[];
  findings: FolderAuditFinding[];
  versionSprawlGroups: FolderAuditVersionSprawlGroup[];
  recommendations: FolderAuditRecommendation[];
  files: FolderAuditFileItem[];
}

export interface FolderAuditVersionSprawlAdvice {
  groupLabel: string;
  recommendedKeepPath: string;
  recommendedKeepName: string;
  reviewPaths: string[];
  rationale: string;
}

export interface AiAuditBrief {
  generated: boolean;
  providerId: string;
  modelId: string;
  locality: "CLOUD" | "LOCAL" | string;
  executiveSummary: string;
  workspaceThemes: string[];
  versionSprawlAdvice: FolderAuditVersionSprawlAdvice[];
  cleanupRecommendations: string[];
  suggestedFolderStrategy: string;
  droppedInvalidCitations: number;
  redactedFilesCount: number;
}

export interface ExecutionResponse {
  id: string;
  profileId: string;
  workflowId: string;
  workflowVersion: string;
  state: ExecutionState;
  inputs: Record<string, unknown>;
  scope: {
    allowedAppBundleIds: string[];
    allowedPaths: string[];
  };
  allowVisualControl: boolean;
  currentStepId?: string | null;
  checkpoint: Record<string, unknown>;
  pendingApproval?: ExecutionApprovalRecord | null;
  summary?: Record<string, unknown> | null;
  error?: {
    code?: string;
    message?: string;
    recoveryHint?: string;
  } | null;
  createdAt: string;
  updatedAt: string;
  completedAt?: string | null;
}

export interface ExecutionEventRecord {
  sequence: number;
  profileId: string;
  executionId: string;
  state: ExecutionState;
  type: string;
  message: string;
  stepId?: string | null;
  payload: Record<string, unknown>;
  createdAt: string;
}

export interface ActionJournalRecord {
  id: string;
  profileId: string;
  executionId: string;
  stepId: string;
  capabilityId: string;
  effectClass: string;
  reversibility: ReversibilityClass;
  status: "PLANNED" | "RECORDED" | "COMPENSATED" | "COMPENSATION_FAILED";
  requestSummary: Record<string, unknown>;
  evidence?: Record<string, unknown> | null;
  createdAt: string;
}

export interface SuggestedFolder {
  label: string;
  path: string;
}

export interface StartExecutionPayload {
  workflowId: string;
  workflowVersion?: string;
  inputs: Record<string, unknown>;
  grantedScope: {
    allowedAppBundleIds: string[];
    allowedPaths: string[];
  };
  allowVisualControl: boolean;
}

export interface ApprovalDecisionPayload {
  decision: "APPROVE" | "REJECT";
  note?: string;
  overrides?: {
    excludedOpIds?: string[];
    categoryOverrides?: Record<string, string>;
    renameOverrides?: Record<string, string>;
    lowConfidenceAction?: string;
  };
}

export async function listWorkflows(): Promise<WorkflowSummary[]> {
  return invoke<WorkflowSummary[]>("list_workflows");
}

export async function getWorkflow(
  workflowId: string,
): Promise<WorkflowPackage> {
  return invoke<WorkflowPackage>("get_workflow", { workflowId });
}

export async function getSuggestedFolders(): Promise<SuggestedFolder[]> {
  return invoke<SuggestedFolder[]>("get_suggested_folders");
}

export async function pickDirectory(
  initialPath?: string,
): Promise<string | null> {
  return invoke<string | null>("pick_directory", {
    initialPath: initialPath?.trim() ? initialPath.trim() : null,
  });
}

export async function pickFile(initialPath?: string): Promise<string | null> {
  return invoke<string | null>("pick_file", {
    initialPath: initialPath?.trim() ? initialPath.trim() : null,
  });
}

export async function startExecution(
  payload: StartExecutionPayload,
  asyncMode = true,
): Promise<ExecutionResponse> {
  return invoke<ExecutionResponse>("start_execution", { payload, asyncMode });
}

export async function listExecutions(limit = 20): Promise<ExecutionResponse[]> {
  return invoke<ExecutionResponse[]>("list_executions", { limit });
}

export async function getExecution(
  executionId: string,
): Promise<ExecutionResponse> {
  return invoke<ExecutionResponse>("get_execution", { executionId });
}

export async function refineExecutionPlan(
  executionId: string,
  instruction: string,
): Promise<PlanRefinementResponse> {
  return invoke<PlanRefinementResponse>("refine_execution_plan", {
    executionId,
    instruction,
  });
}

export async function refineExecutionReport(
  executionId: string,
  instruction: string,
): Promise<ComparisonReport> {
  return invoke<ComparisonReport>("refine_execution_report", {
    executionId,
    instruction,
  });
}

export async function decideApproval(
  executionId: string,
  approvalId: string,
  payload: ApprovalDecisionPayload,
  asyncMode = true,
): Promise<ExecutionResponse> {
  return invoke<ExecutionResponse>("decide_approval", {
    executionId,
    approvalId,
    payload,
    asyncMode,
  });
}

export async function pauseExecution(
  executionId: string,
): Promise<ExecutionResponse> {
  return invoke<ExecutionResponse>("pause_execution", { executionId });
}

export async function resumeExecution(
  executionId: string,
): Promise<ExecutionResponse> {
  return invoke<ExecutionResponse>("resume_execution", { executionId });
}

export async function cancelExecution(
  executionId: string,
): Promise<ExecutionResponse> {
  return invoke<ExecutionResponse>("cancel_execution", { executionId });
}

export async function undoExecution(
  executionId: string,
): Promise<ExecutionResponse> {
  return invoke<ExecutionResponse>("undo_execution", { executionId });
}

export async function getExecutionEvents(
  executionId: string,
  afterSequence = 0,
): Promise<ExecutionEventRecord[]> {
  return invoke<ExecutionEventRecord[]>("get_execution_events", {
    executionId,
    afterSequence,
  });
}

export async function getExecutionJournal(
  executionId: string,
): Promise<ActionJournalRecord[]> {
  return invoke<ActionJournalRecord[]>("get_execution_journal", {
    executionId,
  });
}

export async function revealInFileManager(
  executionId: string,
  path: string,
): Promise<void> {
  return invoke<void>("reveal_in_file_manager", { executionId, path });
}

export async function openFileInDefaultApp(
  executionId: string,
  path: string,
): Promise<void> {
  return invoke<void>("open_file_in_default_app", { executionId, path });
}
