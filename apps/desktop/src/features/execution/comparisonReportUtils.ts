import type { ComparisonReport, ReportRevision } from "@/api/workflowClient";

/** Wraps pre-sanitized HTML+CSS into a strict zero-JS, zero-network srcDoc document. */
export function buildSandboxedSrcDoc(
  sanitizedHtml: string,
  themeMode: string,
): string {
  const colorScheme = themeMode === "LIGHT" ? "light" : "dark";
  return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline';" />
<style>
  *, *::before, *::after { box-sizing: border-box; }
  :root { color-scheme: ${colorScheme}; }
  html, body {
    margin: 0;
    padding: 18px;
    font-family: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif;
    line-height: 1.5;
    -webkit-font-smoothing: antialiased;
  }
  table { border-collapse: collapse; width: 100%; }
  th, td { text-align: left; vertical-align: top; }
</style>
</head>
<body>
${sanitizedHtml}
</body>
</html>`;
}

/**
 * Resolves ordered report revisions, synthesizing Revision 1 from top-level fields
 * for backward compatibility with runs persisted before `revisions` was added.
 */
export function resolveReportRevisions(
  report: ComparisonReport,
): ReportRevision[] {
  if (Array.isArray(report.revisions) && report.revisions.length > 0) {
    return report.revisions;
  }
  return [
    {
      revisionNumber: 1,
      prompt: null,
      title: report.title,
      verdictSummary: report.verdictSummary,
      sanitizedHtml: report.sanitizedHtml,
      fallbackHtmlUsed: report.fallbackHtmlUsed,
      citedSourceIds: report.citedSourceIds,
      warnings: report.warnings,
      suggestions: report.suggestions,
      createdAt: null,
      modelId: report.modelId ?? null,
      latencyMs: report.latencyMs ?? null,
    },
  ];
}
