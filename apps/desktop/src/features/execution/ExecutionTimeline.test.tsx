import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ExecutionTimeline } from "./ExecutionTimeline";

describe("ExecutionTimeline", () => {
  it("does not show a spinning loader on past STARTED events once execution has succeeded", () => {
    const { container } = render(
      <ExecutionTimeline
        executionState="SUCCEEDED"
        events={[
          {
            sequence: 1,
            profileId: "default",
            executionId: "exec_1",
            state: "RUNNING",
            type: "EXECUTION_STARTED",
            message: "Started execution of workflow 'folder-audit'.",
            stepId: "list_entries",
            payload: {},
            createdAt: "2026-12-12T08:00:00Z",
          },
          {
            sequence: 2,
            profileId: "default",
            executionId: "exec_1",
            state: "RUNNING",
            type: "STEP_COMPLETED",
            message: "Completed step 'list_entries' (native.fs.list@1).",
            stepId: "list_entries",
            payload: { capabilityId: "native.fs.list@1" },
            createdAt: "2026-12-12T08:00:01Z",
          },
          {
            sequence: 3,
            profileId: "default",
            executionId: "exec_1",
            state: "SUCCEEDED",
            type: "EXECUTION_SUCCEEDED",
            message: "Workflow 'folder-audit' completed successfully.",
            stepId: null,
            payload: {},
            createdAt: "2026-12-12T08:00:02Z",
          },
        ]}
        journal={[]}
      />,
    );

    expect(container.querySelector(".animate-spin")).toBeNull();
    expect(screen.getByText("List Folder Contents")).toBeInTheDocument();
    expect(screen.getByText("native.fs.list@1")).toBeInTheDocument();
  });

  it("shows a spinning loader only on the latest event while execution is actively RUNNING", () => {
    const { container } = render(
      <ExecutionTimeline
        executionState="RUNNING"
        events={[
          {
            sequence: 1,
            profileId: "default",
            executionId: "exec_2",
            state: "RUNNING",
            type: "EXECUTION_STARTED",
            message: "Started execution of workflow 'workspace-organizer'.",
            stepId: "scan_files",
            payload: {},
            createdAt: "2026-12-12T08:00:00Z",
          },
        ]}
        journal={[]}
      />,
    );

    expect(container.querySelectorAll(".animate-spin")).toHaveLength(1);
  });
});
