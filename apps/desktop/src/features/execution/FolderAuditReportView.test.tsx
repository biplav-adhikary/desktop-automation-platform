import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { AiAuditBrief, FolderAuditReport } from "@/api/workflowClient";
import {
  buildAuditMarkdownReport,
  FolderAuditReportView,
} from "./FolderAuditReportView";

vi.mock("@/api/workflowClient", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/api/workflowClient")>();
  return {
    ...actual,
    revealInFileManager: vi.fn().mockResolvedValue(undefined),
  };
});

const SAMPLE_REPORT: FolderAuditReport = {
  reportId: "audit_test123",
  rootDirectory: "/Users/demo/Downloads/project",
  scannedAt: "2026-12-13T12:00:00Z",
  staleThresholdDays: 90,
  scanTruncated: false,
  filesTruncated: false,
  health: {
    score: 64,
    grade: "NEEDS_CLEANUP",
    headline:
      "Reclaim 30.0 MB by clearing 1 exact duplicate(s) and 1 leftover installer(s).",
    deductions: [
      {
        code: "DUPLICATE_WASTE",
        points: -14,
        summary: "1 exact duplicate file(s) wasting 10.0 MB",
      },
      {
        code: "HYGIENE_ALERTS",
        points: -12,
        summary: "1 exposed credential/key file(s)",
      },
    ],
  },
  summary: {
    totalEntries: 12,
    regularFiles: 10,
    subfolders: 2,
    totalBytes: 42_000_000,
    reclaimableBytes: 30_000_000,
    duplicateFilesCount: 1,
    duplicateWastedBytes: 10_000_000,
    staleFilesCount: 3,
    staleBytes: 22_000_000,
    hygieneAlertsCount: 2,
    highSeverityAlertsCount: 1,
    versionSprawlGroupsCount: 1,
  },
  categoryBreakdown: [
    {
      category: "Installers",
      fileCount: 1,
      totalBytes: 20_000_000,
      percentOfBytes: 47.6,
    },
    {
      category: "Work",
      fileCount: 4,
      totalBytes: 22_000_000,
      percentOfBytes: 52.4,
    },
  ],
  largestFiles: [
    {
      path: "/Users/demo/Downloads/project/ZoomInstaller.dmg",
      relativePath: "ZoomInstaller.dmg",
      name: "ZoomInstaller.dmg",
      category: "Installers",
      sizeBytes: 20_000_000,
      percentOfBytes: 47.6,
      ageDays: 120,
    },
  ],
  subfolderRollup: [
    {
      relativePath: "Client_A",
      fileCount: 4,
      totalBytes: 22_000_000,
      percentOfBytes: 52.4,
    },
  ],
  ageDistribution: [
    {
      bucket: "RECENT_30D",
      label: "Last 30 days",
      fileCount: 5,
      totalBytes: 10_000_000,
    },
    {
      bucket: "AGING_30_90D",
      label: "30–90 days",
      fileCount: 2,
      totalBytes: 10_000_000,
    },
    {
      bucket: "STALE_90_365D",
      label: "90–365 days",
      fileCount: 3,
      totalBytes: 22_000_000,
    },
    {
      bucket: "DORMANT_OVER_1Y",
      label: "Over 1 year",
      fileCount: 0,
      totalBytes: 0,
    },
  ],
  duplicateClusters: [
    {
      sha256Prefix: "abcdef1234",
      canonicalPath: "/Users/demo/Downloads/project/Client_A/Acme.pdf",
      canonicalName: "Acme.pdf",
      duplicatePaths: ["/Users/demo/Downloads/project/Acme (1).pdf"],
      fileSizeBytes: 10_000_000,
      wastedBytes: 10_000_000,
    },
  ],
  findings: [
    {
      id: "find_01",
      severity: "HIGH",
      code: "EXPOSED_CREDENTIALS",
      title: "Exposed credentials, keys, or secrets detected",
      detail: "1 file(s) appear to contain API keys or .env secrets.",
      paths: ["/Users/demo/Downloads/project/prod.env"],
    },
  ],
  versionSprawlGroups: [
    {
      baseStem: "offer letter",
      files: [
        {
          path: "/Users/demo/Downloads/project/Offer_Letter_v2_final.docx",
          relativePath: "Offer_Letter_v2_final.docx",
          name: "Offer_Letter_v2_final.docx",
          sizeBytes: 44_000,
          ageDays: 3,
        },
        {
          path: "/Users/demo/Downloads/project/Offer_Letter_v1.docx",
          relativePath: "Offer_Letter_v1.docx",
          name: "Offer_Letter_v1.docx",
          sizeBytes: 40_000,
          ageDays: 18,
        },
      ],
    },
  ],
  recommendations: [
    {
      id: "rec_rule_organize",
      priority: "HIGH",
      title: "Organize folder & isolate 1 exact duplicate(s)",
      impactSummary: "Reclaims 9.5 MB into _Duplicates/ with 1-click Undo",
      actionType: "HANDOFF_WORKFLOW",
      targetWorkflowId: "workspace-organizer",
      prefillInputs: {
        targetDirectory: "/Users/demo/Downloads/project",
        includeSubfolders: true,
        deduplicateByContent: true,
      },
    },
  ],
  files: [
    {
      path: "/Users/demo/Downloads/project/prod.env",
      relativePath: "prod.env",
      name: "prod.env",
      category: "Other",
      sizeBytes: 1200,
      ageDays: 20,
      isDuplicate: false,
      hasAlert: true,
    },
    {
      path: "/Users/demo/Downloads/project/Acme (1).pdf",
      relativePath: "Acme (1).pdf",
      name: "Acme (1).pdf",
      category: "Work",
      sizeBytes: 10_000_000,
      ageDays: 5,
      isDuplicate: true,
      hasAlert: false,
    },
  ],
};

const SAMPLE_AI_BRIEF: AiAuditBrief = {
  generated: true,
  providerId: "gemini",
  modelId: "gemini-2.5-flash",
  locality: "CLOUD",
  executiveSummary:
    "This folder combines active Q4 client docs with a large leftover Zoom installer.",
  workspaceThemes: ["Client Contracts", "Legacy Installers"],
  versionSprawlAdvice: [
    {
      groupLabel: "Offer Letter",
      recommendedKeepPath:
        "/Users/demo/Downloads/project/Offer_Letter_v2_final.docx",
      recommendedKeepName: "Offer_Letter_v2_final.docx",
      reviewPaths: ["/Users/demo/Downloads/project/Offer_Letter_v1.docx"],
      rationale: "Keep the newer final revision.",
    },
  ],
  cleanupRecommendations: [
    "Remove ZoomInstaller.dmg to free 19.1 MB immediately.",
  ],
  suggestedFolderStrategy:
    "Use standard category folders with an Archive/ dir.",
  droppedInvalidCitations: 1,
  redactedFilesCount: 1,
};

describe("FolderAuditReportView", () => {
  it("renders health score, metrics, AI brief, and triggers workflow handoff", () => {
    const onHandoff = vi.fn();
    render(
      <FolderAuditReportView
        executionId="exec_audit_1"
        rootDirectory={SAMPLE_REPORT.rootDirectory}
        report={SAMPLE_REPORT}
        aiBrief={SAMPLE_AI_BRIEF}
        onHandoffWorkflow={onHandoff}
      />,
    );

    expect(screen.getByText("64")).toBeInTheDocument();
    expect(screen.getByText("Needs Cleanup")).toBeInTheDocument();
    expect(
      screen.getByText("AI Executive Workspace Brief"),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Privacy Shield: 1 redacted locally/i),
    ).toBeInTheDocument();
    expect(screen.getByText("Client Contracts")).toBeInTheDocument();
    expect(
      screen.getByText("Keep: Offer_Letter_v2_final.docx"),
    ).toBeInTheDocument();

    const handoffBtn = screen.getByRole("button", {
      name: /Organize This Folder/i,
    });
    fireEvent.click(handoffBtn);
    expect(onHandoff).toHaveBeenCalledWith("workspace-organizer", {
      targetDirectory: "/Users/demo/Downloads/project",
      includeSubfolders: true,
      deduplicateByContent: true,
    });
  });

  it("renders offline note when AI brief is absent and builds markdown summary", () => {
    render(
      <FolderAuditReportView
        executionId="exec_audit_2"
        rootDirectory={SAMPLE_REPORT.rootDirectory}
        report={SAMPLE_REPORT}
      />,
    );

    expect(screen.getByText(/100% offline/i)).toBeInTheDocument();

    const md = buildAuditMarkdownReport(SAMPLE_REPORT, SAMPLE_AI_BRIEF);
    expect(md).toContain("# Folder Audit Report");
    expect(md).toContain("**64/100**");
    expect(md).toContain("## AI Executive Brief (gemini · gemini-2.5-flash)");
    expect(md).toContain("Exposed credentials, keys, or secrets detected");
  });
});
