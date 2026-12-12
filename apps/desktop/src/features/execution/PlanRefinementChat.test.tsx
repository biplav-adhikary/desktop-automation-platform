import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type { OrganizationPlan } from "@/api/workflowClient";
import { TooltipProvider } from "@/components/ui/tooltip";
import { OrganizationPlanPreview } from "./OrganizationPlanPreview";
import { PlanRefinementChat } from "./PlanRefinementChat";

describe("PlanRefinementChat", () => {
  it("renders conversation turns, privacy badge, and triggers refine on chip click and submit", () => {
    const onRefine = vi.fn();

    render(
      <PlanRefinementChat
        conversation={[
          {
            turnId: "turn_1",
            role: "assistant",
            message:
              "I grouped your files into Finance/2025 Taxes and Code folders.",
            timestamp: "2026-12-12T10:00:00Z",
            suggestions: ["Group Finance by year", "Keep installers untouched"],
          },
        ]}
        suggestions={["Group Finance by year", "Keep installers untouched"]}
        turnCount={1}
        maxTurns={12}
        redactedCount={2}
        refining={false}
        refineError={null}
        onRefine={onRefine}
      />,
    );

    expect(
      screen.getByText(/grouped your files into Finance\/2025 Taxes/i),
    ).toBeInTheDocument();
    expect(screen.getByText("2 Protected")).toBeInTheDocument();
    expect(screen.getByText("Turn 1 / 12")).toBeInTheDocument();

    // Clicking a suggestion pill submits it immediately
    fireEvent.click(
      screen.getByRole("button", { name: "Group Finance by year" }),
    );
    expect(onRefine).toHaveBeenCalledWith("Group Finance by year");

    // Typing a custom instruction and clicking Refine submits it
    const input = screen.getByLabelText(
      "Folder structure refinement instruction",
    );
    fireEvent.change(input, {
      target: { value: "Rename Code folder to Engineering" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Refine" }));
    expect(onRefine).toHaveBeenCalledWith("Rename Code folder to Engineering");
  });
});

describe("OrganizationPlanPreview (AI-Powered & Privacy Shield)", () => {
  it("displays Privacy Shield banner, Ignored Files review panel, nested breadcrumbs, and AI rename toggle", () => {
    const onApprove = vi.fn();
    const plan: OrganizationPlan = {
      planId: "plan_ai_1",
      rootDirectory: "/Users/demo/Downloads",
      defaultLowConfidenceAction: "LEAVE_IN_PLACE",
      summary: {
        totalFilesAnalyzed: 2,
        filesToMove: 2,
        ignoredCount: 1,
        redactedForAiCount: 1,
        renamedCount: 1,
        plannerMode: "AI_POWERED",
      },
      directoriesToCreate: [
        "/Users/demo/Downloads/Finance",
        "/Users/demo/Downloads/Finance/2025 Taxes",
        "/Users/demo/Downloads/Code",
      ],
      operations: [
        {
          opId: "op_1",
          sourcePath: "/Users/demo/Downloads/scan_01.pdf",
          fileName: "scan_01.pdf",
          proposedDestinationPath:
            "/Users/demo/Downloads/Finance/2025 Taxes/Tax Receipt.pdf",
          assignedCategory: "Finance/2025 Taxes",
          action: "MOVE",
          confidence: "HIGH",
          tags: [],
          sizeBytes: 2048,
          reason: "2025 tax receipt",
          targetFileName: "Tax Receipt.pdf",
          redactedForAi: false,
        },
        {
          opId: "op_2",
          sourcePath: "/Users/demo/Downloads/Auth.java",
          fileName: "Auth.java",
          proposedDestinationPath: "/Users/demo/Downloads/Code/Auth.java",
          assignedCategory: "Code",
          action: "MOVE",
          confidence: "HIGH",
          tags: [],
          sizeBytes: 1024,
          reason: "Java source",
          targetFileName: null,
          redactedForAi: true,
        },
      ],
      lowConfidenceItems: [],
      proposedTree: [
        {
          category: "Finance/2025 Taxes",
          folderPath: "/Users/demo/Downloads/Finance/2025 Taxes",
          fileCount: 1,
          totalBytes: 2048,
          opIds: ["op_1"],
          description: "2025 tax receipts and statements",
        },
        {
          category: "Code",
          folderPath: "/Users/demo/Downloads/Code",
          fileCount: 1,
          totalBytes: 1024,
          opIds: ["op_2"],
          description: "Local source code files",
        },
      ],
      skipped: [
        {
          path: "/Users/demo/Downloads/local.env",
          fileName: "local.env",
          relativePath: "local.env",
          matchedPattern: "*.env",
          reasonCode: "IGNORED_BY_PATTERN",
          reasonText: "Ignored by pattern '*.env'",
        },
      ],
      warnings: [],
    };

    render(
      <TooltipProvider>
        <OrganizationPlanPreview
          plan={plan}
          changedOpIds={["op_1"]}
          onApprove={onApprove}
        />
      </TooltipProvider>,
    );

    expect(screen.getByText(/Privacy Shield Active:/i)).toBeInTheDocument();
    expect(
      screen.getByText(/Ignored Files \(1\) — Excluded from AI & Moves/i),
    ).toBeInTheDocument();
    expect(screen.getByText("local.env")).toBeInTheDocument();
    expect(screen.getByText("Pattern: *.env")).toBeInTheDocument();
    expect(screen.getByText("/Finance / 2025 Taxes")).toBeInTheDocument();
    expect(screen.getByText("Tax Receipt.pdf")).toBeInTheDocument();
    expect(screen.getByText("Shielded")).toBeInTheDocument();
    expect(screen.getByText("Updated")).toBeInTheDocument();

    // Toggle "Keep original" on AI rename and approve -> sends __KEEP_ORIGINAL__ override
    fireEvent.click(screen.getByRole("button", { name: "Keep original" }));
    fireEvent.click(screen.getByRole("button", { name: "Apply Changes" }));
    expect(onApprove).toHaveBeenCalledWith(
      expect.objectContaining({
        decision: "APPROVE",
        overrides: expect.objectContaining({
          renameOverrides: { op_1: "__KEEP_ORIGINAL__" },
        }),
      }),
    );
  });
});
