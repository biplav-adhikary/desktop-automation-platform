import { FileText, Image as ImageIcon, Search, Sparkles } from "lucide-react";
import { motion } from "motion/react";
import type { WorkflowThumbnailProps } from "./thumbnailRegistry";

/**
 * Custom animated widget thumbnail for the AI Document & Screenshot Finder workflow.
 * Visualizes a semantic natural-language query resolving across local PDFs and OCR screenshots.
 */
export function DocumentFinderThumb({ isHovered }: WorkflowThumbnailProps) {
  return (
    <div className="relative h-full w-full overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
      {/* Subtle violet/indigo radial glow */}
      <div
        className="pointer-events-none absolute -right-6 -top-6 h-32 w-32 rounded-full blur-2xl transition-opacity duration-500"
        style={{
          background:
            "radial-gradient(circle, var(--thumb-glow-violet) 0%, transparent 72%)",
          opacity: isHovered ? 1 : 0.72,
        }}
      />

      {/* Semantic query bar */}
      <div className="relative z-10 flex items-center gap-2 rounded-lg border border-[var(--status-violet-border)] bg-[var(--bg-surface)] px-2.5 py-1.5 shadow-[var(--shadow-control)]">
        <Search className="h-3 w-3 shrink-0 text-[var(--status-violet)]" />
        <span className="truncate text-[10px] font-medium text-[var(--text-primary)]">
          “2025 car insurance renewal policy”
        </span>
        <Sparkles className="ml-auto h-3 w-3 shrink-0 text-[var(--accent-primary)]" />
      </div>

      {/* Ranked verified matches */}
      <div className="relative z-10 mt-2.5 space-y-1.5">
        <motion.div
          animate={{ x: isHovered ? 3 : 0 }}
          transition={{ duration: 0.25 }}
          className="flex items-center justify-between gap-2 rounded-lg border border-[var(--status-success-border)] bg-[var(--bg-surface)] px-2.5 py-1.5 shadow-[var(--shadow-control)]"
        >
          <div className="flex min-w-0 items-center gap-2">
            <div className="flex h-5 w-5 shrink-0 items-center justify-center rounded-md bg-[var(--status-violet-soft)] text-[var(--status-violet)]">
              <FileText className="h-3 w-3" />
            </div>
            <div className="min-w-0">
              <div className="truncate font-mono text-[10px] font-semibold text-[var(--text-primary)]">
                Auto_Renewal_2025.pdf
              </div>
              <div className="truncate text-[9px] text-[var(--text-muted)]">
                Policy #AUTO-77812 · PDF
              </div>
            </div>
          </div>
          <span className="shrink-0 rounded-full border border-[var(--status-success-border)] bg-[var(--status-success-soft)] px-1.5 py-0.5 text-[9px] font-semibold tabular-nums text-[var(--status-success)]">
            96%
          </span>
        </motion.div>

        <motion.div
          animate={{ x: isHovered ? 1.5 : 0 }}
          transition={{ duration: 0.25, delay: 0.05 }}
          className="flex items-center justify-between gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)]/90 px-2.5 py-1.5"
        >
          <div className="flex min-w-0 items-center gap-2">
            <div className="flex h-5 w-5 shrink-0 items-center justify-center rounded-md bg-[var(--status-info-soft)] text-[var(--status-info)]">
              <ImageIcon className="h-3 w-3" />
            </div>
            <div className="min-w-0">
              <div className="truncate font-mono text-[10px] font-medium text-[var(--text-primary)]">
                Screenshot_ID_Card.png
              </div>
              <div className="truncate text-[9px] text-[var(--text-muted)]">
                On-device OCR match
              </div>
            </div>
          </div>
          <span className="shrink-0 rounded-full border border-[var(--status-violet-border)] bg-[var(--status-violet-soft)] px-1.5 py-0.5 text-[9px] font-semibold tabular-nums text-[var(--status-violet)]">
            89%
          </span>
        </motion.div>
      </div>
    </div>
  );
}
