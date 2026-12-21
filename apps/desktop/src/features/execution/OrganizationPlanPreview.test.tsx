import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { OrganizationPlan } from "@/api/workflowClient";
import { TooltipProvider } from "@/components/ui/tooltip";
import { OrganizationPlanPreview } from "./OrganizationPlanPreview";

const SAMPLE_PLAN: OrganizationPlan = {
  planId: "plan_test_1",
  rootDirectory: "/Users/alice/Downloads",
  defaultLowConfidenceAction: "LEAVE_IN_PLACE",
  summary: {
    regularFilesAnalyzed: 3,
    plannedMoves: 2,
    duplicatesDetected: 1,
    reclaimableDuplicateBytes: 2048,
    lowConfidenceCount: 1,
  },
  directoriesToCreate: [
    "/Users/alice/Downloads/Govt & Official",
    "/Users/alice/Downloads/_Duplicates",
  ],
  operations: [
    {
      opId: "op_0001",
      sourcePath: "/Users/alice/Downloads/passport.pdf",
      fileName: "passport.pdf",
      proposedDestinationPath:
        "/Users/alice/Downloads/Govt & Official/passport.pdf",
      assignedCategory: "Govt & Official",
      action: "MOVE",
      confidence: "HIGH",
      tags: [
        {
          tag: "context:govt",
          source: "FILENAME",
          confidence: 0.88,
          detail: "Matched 'passport' rule.",
        },
      ],
      sizeBytes: 1024,
      reason: "Matched 'passport' rule.",
    },
    {
      opId: "op_0002",
      sourcePath: "/Users/alice/Downloads/passport (1).pdf",
      fileName: "passport (1).pdf",
      proposedDestinationPath:
        "/Users/alice/Downloads/_Duplicates/passport (1).pdf",
      assignedCategory: "_Duplicates",
      action: "QUARANTINE_DUPLICATE",
      confidence: "HIGH",
      tags: [
        {
          tag: "dup:exact",
          source: "SHA256",
          confidence: 1.0,
          detail: "Exact duplicate of passport.pdf",
        },
      ],
      duplicateOf: "/Users/alice/Downloads/passport.pdf",
      sizeBytes: 2048,
      reason: "Exact SHA-256 duplicate of 'passport.pdf'.",
    },
    {
      opId: "op_0003",
      sourcePath: "/Users/alice/Downloads/scan_09.pdf",
      fileName: "scan_09.pdf",
      proposedDestinationPath: "/Users/alice/Downloads/scan_09.pdf",
      assignedCategory: "Documents",
      action: "SKIP",
      confidence: "LOW",
      tags: [],
      sizeBytes: 512,
      reason: "Generic or ambiguous signals — available for optional review.",
    },
  ],
  lowConfidenceItems: [
    {
      opId: "op_0003",
      sourcePath: "/Users/alice/Downloads/scan_09.pdf",
      fileName: "scan_09.pdf",
      proposedDestinationPath: "/Users/alice/Downloads/scan_09.pdf",
      assignedCategory: "Documents",
      action: "SKIP",
      confidence: "LOW",
      tags: [],
      sizeBytes: 512,
      reason: "Generic or ambiguous signals — available for optional review.",
    },
  ],
  proposedTree: [
    {
      category: "Govt & Official",
      folderPath: "/Users/alice/Downloads/Govt & Official",
      fileCount: 1,
      totalBytes: 1024,
      opIds: ["op_0001"],
    },
    {
      category: "_Duplicates",
      folderPath: "/Users/alice/Downloads/_Duplicates",
      fileCount: 1,
      totalBytes: 2048,
      opIds: ["op_0002"],
    },
  ],
  skipped: [],
  warnings: [],
};

function renderPreview(
  onApprove = vi.fn().mockResolvedValue(undefined),
  onReject = vi.fn().mockResolvedValue(undefined),
) {
  render(
    <TooltipProvider>
      <OrganizationPlanPreview
        plan={SAMPLE_PLAN}
        submitting={false}
        onApprove={onApprove}
        onReject={onReject}
      />
    </TooltipProvider>,
  );
  return { onApprove, onReject };
}

describe("OrganizationPlanPreview", () => {
  it("renders tree and lets users apply immediately with zero friction", () => {
    const { onApprove } = renderPreview();

    expect(screen.getByText("/Govt & Official")).toBeInTheDocument();
    expect(screen.getByText("passport.pdf")).toBeInTheDocument();
    expect(screen.getByText("context:govt")).toBeInTheDocument();
    expect(screen.getByText("Duplicate")).toBeInTheDocument();

    // Low-confidence drawer stays collapsed by default (zero friction)
    expect(screen.queryByLabelText("Category for scan_09.pdf")).toBeNull();

    // Clicking Apply Changes immediately submits APPROVE without forcing review
    fireEvent.click(screen.getByText("Apply Changes"));
    expect(onApprove).toHaveBeenCalledWith(
      expect.objectContaining({
        decision: "APPROVE",
        overrides: expect.objectContaining({
          excludedOpIds: [],
          categoryOverrides: {},
        }),
      }),
    );
  });

  it("allows optional low-confidence classification overrides before applying", () => {
    const { onApprove } = renderPreview();

    fireEvent.click(
      screen.getByText("Review 1 Low-Confidence File(s) (Optional)"),
    );
    const select = screen.getByLabelText("Category for scan_09.pdf");
    fireEvent.change(select, { target: { value: "Work" } });

    fireEvent.click(screen.getByText("Apply Changes"));
    expect(onApprove).toHaveBeenCalledWith(
      expect.objectContaining({
        decision: "APPROVE",
        overrides: expect.objectContaining({
          categoryOverrides: { op_0003: "Work" },
        }),
      }),
    );
  });

  it("shows grouped skipped read-error counts and expandable extraction warnings", () => {
    const planWithIssues: OrganizationPlan = {
      ...SAMPLE_PLAN,
      skipped: [
        {
          path: "/Users/alice/Downloads/locked.pdf",
          fileName: "locked.pdf",
          reasonCode: "FILE_READ_ERROR",
          reasonText: "Skipped due to file read error: Access is denied",
        },
      ],
      warnings: [
        {
          code: "TEXT_EXTRACTION_SKIPPED",
          fileName: "corrupt.pdf",
          path: "/Users/alice/Downloads/corrupt.pdf",
          message:
            "Skipped deep text extraction for 'corrupt.pdf' (Invalid PDF header); organized using filename & metadata.",
        },
      ],
    };

    render(
      <TooltipProvider>
        <OrganizationPlanPreview
          plan={planWithIssues}
          submitting={false}
          onApprove={vi.fn()}
          onReject={vi.fn()}
        />
      </TooltipProvider>,
    );

    const skippedBtn = screen.getByText(
      /1 file\(s\) skipped due to read or access errors/i,
    );
    expect(skippedBtn).toBeInTheDocument();
    fireEvent.click(skippedBtn);
    expect(screen.getByText("locked.pdf")).toBeInTheDocument();
    expect(
      screen.getByText(/Skipped due to file read error: Access is denied/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/1 file\(s\) skipped deep text extraction/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Skipped deep text extraction for 'corrupt\.pdf'/i),
    ).toBeInTheDocument();
  });
});
