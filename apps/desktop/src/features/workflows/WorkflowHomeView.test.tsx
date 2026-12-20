import { fireEvent, render, screen, within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { WorkflowSummary } from "@/api/workflowClient";
import { INITIAL_APP_STORE_STATE, useAppStore } from "@/stores/useAppStore";
import { WorkflowHomeView } from "./WorkflowHomeView";

const WORKFLOWS: WorkflowSummary[] = [
  {
    id: "workspace-organizer",
    version: "1.0.0",
    name: "Smart Workspace Organizer",
    description: "Rule-based file organizer",
    category: "cleanup",
    executionMode: "DETERMINISTIC",
    connectivity: "OFFLINE_CAPABLE",
    reversibility: "REVERSIBLE",
    requiredCapabilities: [],
  },
  {
    id: "ai-folder-organizer",
    version: "1.0.0",
    name: "AI Folder Organizer",
    description: "AI-powered organizer",
    category: "cleanup",
    executionMode: "AI_POWERED",
    connectivity: "EITHER",
    reversibility: "REVERSIBLE",
    requiredCapabilities: [],
  },
  {
    id: "compare-and-decide",
    version: "1.0.0",
    name: "Cross-Window Compare & Decide",
    description: "Compare open tabs, windows, and local documents side by side",
    category: "decisions",
    executionMode: "AI_POWERED",
    connectivity: "EITHER",
    reversibility: "REVERSIBLE",
    requiredCapabilities: [],
  },
  {
    id: "folder-audit",
    version: "2.0.0",
    name: "Folder & Workspace Audit",
    description: "Workspace health audit",
    category: "insights",
    executionMode: "AI_POWERED",
    connectivity: "EITHER",
    reversibility: "REVERSIBLE",
    requiredCapabilities: [],
  },
];

describe("WorkflowHomeView mode and category filters", () => {
  beforeEach(() => {
    useAppStore.setState({ ...INITIAL_APP_STORE_STATE });
  });

  it("filters workflows accurately when clicking Rule-Based, AI-Powered, and All", () => {
    render(
      <WorkflowHomeView
        workflows={WORKFLOWS}
        loading={false}
        error={null}
        executions={[]}
        onRefresh={vi.fn()}
      />,
    );

    const typeGroup = screen.getByRole("group", {
      name: /Filter workflows by type/i,
    });
    const allBtn = within(typeGroup).getByRole("button", { name: /All/i });
    const ruleBtn = within(typeGroup).getByRole("button", {
      name: /Rule-Based/i,
    });
    const aiBtn = within(typeGroup).getByRole("button", {
      name: /AI-Powered/i,
    });

    // Initially All (4 workflows)
    expect(allBtn).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByText("Smart Workspace Organizer")).toBeInTheDocument();
    expect(screen.getByText("AI Folder Organizer")).toBeInTheDocument();
    expect(screen.getByText("Folder & Workspace Audit")).toBeInTheDocument();

    // Click Rule-Based -> only deterministic workflow shown
    fireEvent.click(ruleBtn);
    expect(ruleBtn).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByText("Smart Workspace Organizer")).toBeInTheDocument();
    expect(screen.queryByText("AI Folder Organizer")).not.toBeInTheDocument();
    expect(
      screen.queryByText("Folder & Workspace Audit"),
    ).not.toBeInTheDocument();

    // Click AI-Powered -> only AI workflows shown
    fireEvent.click(aiBtn);
    expect(aiBtn).toHaveAttribute("aria-pressed", "true");
    expect(
      screen.queryByText("Smart Workspace Organizer"),
    ).not.toBeInTheDocument();
    expect(screen.getByText("AI Folder Organizer")).toBeInTheDocument();
    expect(
      screen.getByText("Cross-Window Compare & Decide"),
    ).toBeInTheDocument();
    expect(screen.getByText("Folder & Workspace Audit")).toBeInTheDocument();

    // Select Decisions topic under AI-Powered, then switch to Rule-Based -> auto-resets topic cleanly
    const topicGroup = screen.getByRole("group", {
      name: /Filter workflows by category/i,
    });
    fireEvent.click(
      within(topicGroup).getByRole("button", { name: /Decisions/i }),
    );
    expect(
      screen.getByText("Cross-Window Compare & Decide"),
    ).toBeInTheDocument();
    expect(screen.queryByText("AI Folder Organizer")).not.toBeInTheDocument();

    fireEvent.click(ruleBtn);
    expect(screen.getByText("Smart Workspace Organizer")).toBeInTheDocument();

    // Switch back to All
    fireEvent.click(allBtn);
    expect(screen.getByText("Smart Workspace Organizer")).toBeInTheDocument();
    expect(screen.getByText("AI Folder Organizer")).toBeInTheDocument();
  });
});
