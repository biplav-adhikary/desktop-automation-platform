import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import * as workflowClient from "@/api/workflowClient";
import { DocumentResultsView } from "./DocumentResultsView";

describe("DocumentResultsView", () => {
  it("renders ranked verified matches and triggers scoped reveal/open commands", async () => {
    const revealSpy = vi
      .spyOn(workflowClient, "revealInFileManager")
      .mockResolvedValue();
    const openSpy = vi
      .spyOn(workflowClient, "openFileInDefaultApp")
      .mockResolvedValue();

    render(
      <DocumentResultsView
        executionId="exec-doc-1"
        platformHint="macos"
        result={{
          verified: true,
          query: "car insurance renewal",
          rootDirectory: "/Users/you/Documents",
          totalScanned: 24,
          candidatesEvaluated: 8,
          hallucinationsFiltered: 1,
          providerId: "gemini",
          modelId: "gemini-2.5-flash",
          locality: "CLOUD",
          inputTokens: 410,
          outputTokens: 120,
          matches: [
            {
              rank: 1,
              docId: "D1",
              path: "/Users/you/Documents/Insurance/Auto_2025.pdf",
              relativePath: "Insurance/Auto_2025.pdf",
              fileName: "Auto_2025.pdf",
              sizeBytes: 51_200,
              mimeType: "application/pdf",
              extractionMethod: "pdf",
              relevanceScore: 95,
              confidence: "HIGH",
              summary: "2025 auto policy renewal notice.",
              reason: "Contains policy number and renewal dates.",
              matchedExcerpts: ["Policy #AUTO-77812"],
            },
            {
              rank: 2,
              docId: "D2",
              path: "/Users/you/Documents/Screenshot_Card.png",
              relativePath: "Screenshot_Card.png",
              fileName: "Screenshot_Card.png",
              sizeBytes: 22_000,
              mimeType: "image/png",
              extractionMethod: "vision_ocr",
              relevanceScore: 87,
              confidence: "HIGH",
              summary: "Insurance card screenshot.",
              reason: "OCR text matches auto policy ID.",
              matchedExcerpts: ["ID Card AUTO-77812"],
            },
          ],
        }}
      />,
    );

    expect(screen.getByText("Auto_2025.pdf")).toBeInTheDocument();
    expect(screen.getByText("On-device OCR")).toBeInTheDocument();
    expect(
      screen.getByText(/filtered 1 unverified model reference/i),
    ).toBeInTheDocument();

    const revealButtons = screen.getAllByRole("button", {
      name: /Reveal in Finder/i,
    });
    expect(revealButtons[0]).toBeDefined();
    fireEvent.click(revealButtons[0]!);
    await waitFor(() =>
      expect(revealSpy).toHaveBeenCalledWith(
        "exec-doc-1",
        "/Users/you/Documents/Insurance/Auto_2025.pdf",
      ),
    );

    const openButtons = screen.getAllByRole("button", { name: /^Open$/i });
    expect(openButtons[0]).toBeDefined();
    await waitFor(() => expect(openButtons[0]).toBeEnabled());
    fireEvent.click(openButtons[0]!);
    await waitFor(() =>
      expect(openSpy).toHaveBeenCalledWith(
        "exec-doc-1",
        "/Users/you/Documents/Insurance/Auto_2025.pdf",
      ),
    );
  });
});
