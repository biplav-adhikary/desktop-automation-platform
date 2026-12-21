import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { MotionConfig } from "motion/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { ExecutionResponse } from "@/api/workflowClient";
import { TooltipProvider } from "@/components/ui/tooltip";
import { ActivityView } from "./ActivityView";

function makeExecution(id: string, index: number): ExecutionResponse {
  return {
    id,
    profileId: "default",
    workflowId: index % 2 === 0 ? "workspace-organizer" : "folder-audit",
    workflowVersion: "1.0.0",
    state: "SUCCEEDED",
    currentStepId: null,
    allowVisualControl: false,
    inputs: { targetDirectory: `/Users/alice/Downloads/run-${index}` },
    scope: {
      allowedPaths: [`/Users/alice/Downloads/run-${index}`],
      allowedAppBundleIds: [],
    },
    checkpoint: {},
    summary: {},
    error: null,
    pendingApproval: null,
    createdAt: "2026-12-12T10:00:00Z",
    updatedAt: "2026-12-12T10:05:00Z",
    completedAt: "2026-12-12T10:05:00Z",
  };
}

describe("ActivityView layout modes", () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("renders scrollable multi-run list and supports toggle-hide and Focus View transitions", () => {
    const executions = Array.from({ length: 6 }, (_, idx) =>
      makeExecution(`exec_run_${idx + 1}`, idx + 1),
    );
    const onSelectExecution = vi.fn();

    render(
      <MotionConfig reducedMotion="always">
        <TooltipProvider>
          <ActivityView
            executions={executions}
            activeExecution={executions[0]!}
            events={[]}
            journal={[]}
            actionPending={false}
            actionError={null}
            onSelectExecution={onSelectExecution}
            onDecideApproval={vi.fn()}
            onPause={vi.fn()}
            onResume={vi.fn()}
            onCancel={vi.fn()}
            onUndo={vi.fn()}
            onGoToWorkflows={vi.fn()}
          />
        </TooltipProvider>
      </MotionConfig>,
    );

    // All 6 runs appear in the independently scrollable Activity list
    const listAside = screen.getByLabelText("Activity runs list");
    expect(within(listAside).getByText("6 run(s)")).toBeInTheDocument();
    expect(
      within(listAside).getByText("/Users/alice/Downloads/run-6"),
    ).toBeInTheDocument();

    // Clicking the currently selected run toggles details hidden (list mode)
    const firstRunBtn = within(listAside)
      .getByText("/Users/alice/Downloads/run-1")
      .closest("button")!;
    fireEvent.click(firstRunBtn);
    expect(
      screen.getByRole("button", { name: "Show Details" }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Focus View/i })).toBeNull();

    // Clicking another run selects it and brings details back into split view
    const secondRunBtn = within(screen.getByLabelText("Activity runs list"))
      .getByText("/Users/alice/Downloads/run-2")
      .closest("button")!;
    fireEvent.click(secondRunBtn);
    expect(onSelectExecution).toHaveBeenCalledWith("exec_run_2");
    expect(
      screen.getByRole("button", { name: /Focus View/i }),
    ).toBeInTheDocument();

    // Entering Focus View hides the left rail and shows All Activity + run steppers
    fireEvent.click(screen.getByRole("button", { name: /Focus View/i }));
    expect(
      screen.getByRole("button", { name: /All Activity \(6\)/i }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Next run" }),
    ).toBeInTheDocument();

    // Clicking Next run navigates to the next execution
    fireEvent.click(screen.getByRole("button", { name: "Next run" }));
    expect(onSelectExecution).toHaveBeenCalledWith("exec_run_2");

    // Returning via All Activity restores the master rail
    fireEvent.click(
      screen.getByRole("button", { name: /All Activity \(6\)/i }),
    );
    expect(screen.getByLabelText("Activity runs list")).toBeInTheDocument();
  });

  it("constrains master rail and filter tabs cleanly in narrow viewports without horizontal cropping", () => {
    const executions = [makeExecution("exec_narrow_1", 1)];
    const origMatchMedia = window.matchMedia;
    window.matchMedia = vi.fn().mockImplementation((query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    }));

    try {
      render(
        <MotionConfig reducedMotion="always">
          <TooltipProvider>
            <ActivityView
              executions={executions}
              activeExecution={executions[0]!}
              events={[]}
              journal={[]}
              actionPending={false}
              actionError={null}
              onSelectExecution={vi.fn()}
              onDecideApproval={vi.fn()}
              onPause={vi.fn()}
              onResume={vi.fn()}
              onCancel={vi.fn()}
              onUndo={vi.fn()}
              onGoToWorkflows={vi.fn()}
            />
          </TooltipProvider>
        </MotionConfig>,
      );

      const listAside = screen.getByLabelText("Activity runs list");
      expect(listAside.className).toContain("min-w-0");
      expect(listAside.className).toContain("max-w-full");
      expect(listAside.className).toContain("w-full");

      for (const tabLabel of ["All", "Approvals", "Active", "Done"]) {
        const tab = within(listAside).getByRole("tab", { name: tabLabel });
        expect(tab.className).toContain("min-w-0");
        expect(tab.className).toContain("truncate");
      }
    } finally {
      window.matchMedia = origMatchMedia;
    }
  });

  it("displays skipped files and extraction warnings on completed organizer runs", () => {
    const exec: ExecutionResponse = {
      ...makeExecution("exec_ai_org_1", 0),
      workflowId: "ai-folder-organizer",
      summary: {
        applyResult: {
          verified: true,
          partialSuccess: true,
          movedCount: 4,
          failedCount: 1,
          failedItems: [
            {
              fileName: "open_in_word.docx",
              sourcePath: "C:\\Users\\alice\\Downloads\\open_in_word.docx",
              reason: "File is in use by another process.",
            },
          ],
        },
        planSkipped: [
          {
            fileName: "locked_secret.pdf",
            reasonCode: "FILE_READ_ERROR",
            reasonText: "Skipped due to file read error: Access denied",
          },
        ],
        planWarnings: [
          {
            code: "TEXT_EXTRACTION_SKIPPED",
            fileName: "corrupt_scan.pdf",
            message:
              "Skipped deep text extraction for 'corrupt_scan.pdf' (malformed PDF); organized using filename & metadata.",
          },
        ],
      },
    };

    render(
      <MotionConfig reducedMotion="always">
        <TooltipProvider>
          <ActivityView
            executions={[exec]}
            activeExecution={exec}
            events={[]}
            journal={[]}
            actionPending={false}
            actionError={null}
            onSelectExecution={vi.fn()}
            onDecideApproval={vi.fn()}
            onPause={vi.fn()}
            onResume={vi.fn()}
            onCancel={vi.fn()}
            onUndo={vi.fn()}
            onGoToWorkflows={vi.fn()}
          />
        </TooltipProvider>
      </MotionConfig>,
    );

    expect(
      screen.getByText(/1 file\(s\) skipped due to file lock or move error/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/1 file\(s\) skipped due to read\/access error/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/1 file\(s\) skipped deep text extraction/i),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByText(/Skipped Files & Run Notes/i));
    expect(screen.getByText("open_in_word.docx")).toBeInTheDocument();
    expect(
      screen.getByText(/File is in use by another process/i),
    ).toBeInTheDocument();
    expect(screen.getByText("locked_secret.pdf")).toBeInTheDocument();
    expect(screen.getByText("corrupt_scan.pdf")).toBeInTheDocument();
  });
});
