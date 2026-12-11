import { Sparkles } from "lucide-react";
import { BlurText } from "@/components/effects/BlurText";
import { Badge } from "@/components/ui/badge";

export function WelcomeStep() {
  return (
    <div className="space-y-5">
      <Badge variant="accent" className="px-3 py-1">
        <Sparkles className="h-3 w-3" />
        Workflow-first desktop automation
      </Badge>

      <h1 className="text-2xl font-semibold leading-tight tracking-[-0.02em] text-[var(--text-primary)] sm:text-3xl">
        <BlurText
          text="Describe the outcome. Skip the busywork."
          accentFromWord={3}
        />
      </h1>

      <p className="text-[13.5px] leading-relaxed text-[var(--text-secondary)]">
        Pick a reusable workflow, describe the outcome you want, and let
        Automate handle files, documents, research, and cross-app routines —
        without writing scripts, rigid macros, or starting from a blank chatbot.
      </p>

      <div className="grid grid-cols-1 gap-3 pt-1 sm:grid-cols-3">
        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <Badge variant="success" className="mb-2">
            Rule-Based
          </Badge>
          <div className="mb-1 text-xs font-medium text-[var(--text-primary)]">
            Fast &amp; 100% Offline
          </div>
          <p className="text-xs leading-relaxed text-[var(--text-muted)]">
            Deterministic local routines for files, exports, and structured
            tasks with zero cloud calls.
          </p>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <Badge variant="violet" className="mb-2">
            AI-Powered
          </Badge>
          <div className="mb-1 text-xs font-medium text-[var(--text-primary)]">
            Semantic Understanding
          </div>
          <p className="text-xs leading-relaxed text-[var(--text-muted)]">
            Search documents, synthesize research, and interpret complex inputs
            using your preferred model.
          </p>
        </div>

        <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3.5">
          <Badge variant="accent" className="mb-2">
            Hybrid
          </Badge>
          <div className="mb-1 text-xs font-medium text-[var(--text-primary)]">
            AI Reasoning, Safe Execution
          </div>
          <p className="text-xs leading-relaxed text-[var(--text-muted)]">
            Combine AI judgment with predictable local steps and explicit
            approval before changes apply.
          </p>
        </div>
      </div>
    </div>
  );
}
