import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { ComparisonReport } from "@/api/workflowClient";
import { ComparisonReportView } from "./ComparisonReportView";

const SAMPLE_REPORT: ComparisonReport = {
  verified: true,
  reportId: "cmp_abc123",
  decisionCategory: "Shopping & Purchases",
  reportStyle: "CREATIVE",
  themeMode: "DARK",
  title: "MacBook Pro 14 vs ThinkPad X1",
  verdictSummary:
    "MacBook Pro leads on battery efficiency (S1), while ThinkPad X1 offers lower upfront price (S2).",
  sanitizedHtml:
    "<main><h1>Head-to-Head</h1><p>Comparing verified features.</p></main>",
  fallbackHtmlUsed: false,
  sanitizedElementsStripped: 1,
  citedSourceIds: ["S1", "S2"],
  droppedInvalidCitations: 0,
  totalRedactedItems: 3,
  sources: [
    {
      sourceId: "S1",
      sourceType: "SNAPPED_TAB",
      appName: "Safari",
      bundleId: "com.apple.Safari",
      title: "MacBook Pro 14",
      charCount: 3400,
      redactedItemCount: 2,
      sparseTextWarning: false,
      sensitiveWarning: false,
      sensitiveReason: null,
    },
    {
      sourceId: "S2",
      sourceType: "OPEN_WINDOW",
      appName: "Google Chrome",
      bundleId: "com.google.Chrome",
      title: "ThinkPad X1",
      charCount: 95,
      redactedItemCount: 1,
      sparseTextWarning: true,
      sensitiveWarning: false,
      sensitiveReason: null,
    },
  ],
  warnings: ["S2 exposed minimal Accessibility text (< 120 chars)."],
  conversation: [],
  suggestions: ["Compare 3-year total cost including warranty"],
  turnCount: 0,
  maxTurns: 6,
  providerId: "gemini",
  modelId: "gemini-2.5-flash",
  locality: "CLOUD",
  latencyMs: 1450,
};

const MULTI_REVISION_REPORT: ComparisonReport = {
  ...SAMPLE_REPORT,
  reportId: "cmp_multi",
  title: "Battery & Warranty Deep Dive",
  verdictSummary: "Updated verdict focusing on battery and 3-year warranty.",
  sanitizedHtml: "<main><h1>Battery Deep Dive</h1></main>",
  turnCount: 1,
  revisions: [
    {
      revisionNumber: 1,
      prompt: null,
      title: "MacBook Pro 14 vs ThinkPad X1",
      verdictSummary:
        "MacBook Pro leads on battery efficiency (S1), while ThinkPad X1 offers lower upfront price (S2).",
      sanitizedHtml:
        "<main><h1>Head-to-Head</h1><p>Initial v1 content.</p></main>",
      fallbackHtmlUsed: false,
      citedSourceIds: ["S1", "S2"],
      warnings: [],
      suggestions: ["Compare 3-year total cost including warranty"],
      createdAt: "2026-12-18T10:00:00Z",
      modelId: "gemini-2.5-flash",
      latencyMs: 1450,
    },
    {
      revisionNumber: 2,
      prompt: "Compare 3-year total cost including warranty",
      title: "Battery & Warranty Deep Dive",
      verdictSummary:
        "Updated verdict focusing on battery and 3-year warranty.",
      sanitizedHtml: "<main><h1>Battery Deep Dive</h1></main>",
      fallbackHtmlUsed: false,
      citedSourceIds: ["S1", "S2"],
      warnings: [],
      suggestions: ["Compare screen brightness"],
      createdAt: "2026-12-18T10:01:00Z",
      modelId: "gemini-2.5-flash",
      latencyMs: 920,
    },
  ],
};

describe("ComparisonReportView", () => {
  beforeEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("renders report in an opaque sandbox='' iframe with strict CSP and outer Privacy Shield badges", () => {
    const onRefineReport = vi.fn();
    render(
      <ComparisonReportView
        executionId="exec_99"
        report={SAMPLE_REPORT}
        onRefineReport={onRefineReport}
      />,
    );

    const iframe = screen.getByTitle(
      "MacBook Pro 14 vs ThinkPad X1",
    ) as HTMLIFrameElement;
    expect(iframe).toBeInTheDocument();
    expect(iframe.getAttribute("sandbox")).toBe("");

    const srcDoc = iframe.getAttribute("srcdoc") ?? "";
    expect(srcDoc).toContain("default-src 'none'; style-src 'unsafe-inline';");
    expect(srcDoc).toContain("<h1>Head-to-Head</h1>");

    expect(
      screen.getByText(/Privacy Shield \(3 scrubbed · 1 HTML stripped\)/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/S2 exposed minimal Accessibility text/i),
    ).toBeInTheDocument();

    fireEvent.click(
      screen.getByRole("button", {
        name: /Compare 3-year total cost including warranty/i,
      }),
    );
    expect(onRefineReport).toHaveBeenCalledWith(
      "exec_99",
      "Compare 3-year total cost including warranty",
    );
  });

  it("switches between v1 and v2 revisions and opens/closes Full-Screen Comparison Studio", async () => {
    const onRefineReport = vi.fn();
    render(
      <ComparisonReportView
        executionId="exec_multi"
        report={MULTI_REVISION_REPORT}
        onRefineReport={onRefineReport}
      />,
    );

    // Defaults to latest revision (v2)
    const v2Iframe = screen.getByTitle(
      "Battery & Warranty Deep Dive",
    ) as HTMLIFrameElement;
    expect(v2Iframe.getAttribute("srcdoc")).toContain(
      "<h1>Battery Deep Dive</h1>",
    );

    // Switch back to v1 via revision tab
    fireEvent.click(screen.getByRole("tab", { name: /v1 Initial/i }));
    const v1Iframe = screen.getByTitle(
      "MacBook Pro 14 vs ThinkPad X1",
    ) as HTMLIFrameElement;
    expect(v1Iframe.getAttribute("srcdoc")).toContain("Initial v1 content.");

    // Open Full-Screen Studio portal
    fireEvent.click(
      screen.getByRole("button", { name: /Full-Screen Studio/i }),
    );
    const dialog = await screen.findByRole("dialog", {
      name: /Comparison Studio:/i,
    });
    expect(dialog).toBeInTheDocument();

    // Studio renders sandbox='' iframe with strict CSP and allows toggling Q&A rail
    const studioIframe = within(dialog).getByTitle(
      "MacBook Pro 14 vs ThinkPad X1",
    ) as HTMLIFrameElement;
    expect(studioIframe.getAttribute("sandbox")).toBe("");
    expect(studioIframe.getAttribute("srcdoc")).toContain(
      "default-src 'none'; style-src 'unsafe-inline';",
    );

    expect(
      within(dialog).getByLabelText("Follow-up Q&A and revisions"),
    ).toBeInTheDocument();
    fireEvent.click(within(dialog).getByRole("button", { name: /Hide Q&A/i }));
    expect(
      within(dialog).queryByLabelText("Follow-up Q&A and revisions"),
    ).toBeNull();
    fireEvent.click(within(dialog).getByRole("button", { name: /Show Q&A/i }));
    expect(
      within(dialog).getByLabelText("Follow-up Q&A and revisions"),
    ).toBeInTheDocument();

    // Escape closes the studio
    fireEvent.keyDown(window, { key: "Escape" });
    await waitFor(() => {
      expect(
        screen.queryByRole("dialog", { name: /Comparison Studio:/i }),
      ).toBeNull();
    });
  });
});
