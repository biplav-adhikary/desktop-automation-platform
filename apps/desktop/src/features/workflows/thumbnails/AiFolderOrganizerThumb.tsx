import { FolderTree, ShieldCheck, Sparkles } from "lucide-react";
import { motion } from "motion/react";
import type { WorkflowThumbnailProps } from "./thumbnailRegistry";

const FOLDERS = [
  {
    name: "Finance / 2025",
    count: "6 files",
    tone: "bg-[var(--status-success-soft)] border-[var(--status-success-border)] text-[var(--status-success)]",
    delay: 0,
  },
  {
    name: "Clients / Acme",
    count: "4 files",
    tone: "bg-[var(--accent-soft)] border-[var(--accent-border)] text-[var(--accent-primary-hover)]",
    delay: 0.05,
  },
  {
    name: "Private (Shielded)",
    count: "3 files",
    tone: "bg-[var(--status-violet-soft)] border-[var(--status-violet-border)] text-[var(--status-violet)]",
    delay: 0.1,
  },
];

export function AiFolderOrganizerThumb({ isHovered }: WorkflowThumbnailProps) {
  return (
    <div className="relative flex h-full w-full items-center justify-center overflow-hidden bg-[var(--bg-canvas)] p-4">
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 opacity-75"
        style={{
          background:
            "radial-gradient(circle at 22% 20%, var(--status-violet-soft), transparent 55%), radial-gradient(circle at 80% 85%, var(--accent-soft), transparent 55%)",
        }}
      />

      <div className="relative z-10 flex w-full max-w-[260px] flex-col gap-2">
        {/* Mini AI Prompt Pill */}
        <motion.div
          animate={{ y: isHovered ? -2 : 0 }}
          transition={{ duration: 0.25 }}
          className="flex items-center justify-between gap-2 rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 py-1.5 text-[11px] shadow-[var(--shadow-control)]"
        >
          <span className="flex items-center gap-1.5 truncate font-medium text-[var(--text-primary)]">
            <Sparkles className="h-3 w-3 shrink-0 text-[var(--status-violet)]" />
            <span className="truncate">“Group by client &amp; year”</span>
          </span>
          <span className="inline-flex shrink-0 items-center gap-1 rounded-full border border-[var(--status-success-border)] bg-[var(--status-success-soft)] px-1.5 py-0.5 text-[10px] font-semibold text-[var(--status-success)]">
            <ShieldCheck className="h-2.5 w-2.5" />
            Shield
          </span>
        </motion.div>

        {/* Nested Folder Preview Stack */}
        <div className="space-y-1.5">
          {FOLDERS.map((folder, index) => (
            <motion.div
              key={folder.name}
              animate={{
                x: isHovered ? (index % 2 === 0 ? 4 : -2) : 0,
                scale: isHovered ? 1.015 : 1,
              }}
              transition={{
                duration: 0.28,
                delay: folder.delay,
                ease: [0.16, 1, 0.3, 1],
              }}
              className="flex items-center justify-between gap-2 rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 py-1.5 shadow-[var(--shadow-control)]"
            >
              <span className="flex items-center gap-2 text-[11px] font-semibold text-[var(--text-primary)]">
                <span
                  className={`flex h-5 w-5 items-center justify-center rounded-md border ${folder.tone}`}
                >
                  <FolderTree className="h-3 w-3" />
                </span>
                <span className="truncate">{folder.name}</span>
              </span>
              <span className="shrink-0 font-mono text-[10px] text-[var(--text-muted)]">
                {folder.count}
              </span>
            </motion.div>
          ))}
        </div>
      </div>
    </div>
  );
}
