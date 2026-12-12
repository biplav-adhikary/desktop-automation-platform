import {
  AlertCircle,
  Loader2,
  Send,
  ShieldCheck,
  Sparkles,
  User,
} from "lucide-react";
import {
  useEffect,
  useRef,
  useState,
  type FormEvent,
  type KeyboardEvent,
} from "react";
import type { PlanConversationTurn } from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import { AiErrorFallbackCard, isAiModelError } from "./AiErrorFallbackCard";

export interface PlanRefinementChatProps {
  conversation: PlanConversationTurn[];
  suggestions: string[];
  turnCount: number;
  maxTurns: number;
  redactedCount?: number;
  refining: boolean;
  refineError: string | null;
  disabled?: boolean;
  onRefine: (instruction: string) => void | Promise<void>;
}

/**
 * Workflow-first conversational plan refiner embedded inside AWAITING_APPROVAL.
 * Iterates strictly on the proposed OrganizationPlan before deterministic apply.
 */
export function PlanRefinementChat({
  conversation,
  suggestions,
  turnCount,
  maxTurns,
  redactedCount = 0,
  refining,
  refineError,
  disabled = false,
  onRefine,
}: PlanRefinementChatProps) {
  const [draft, setDraft] = useState("");
  const scrollEndRef = useRef<HTMLDivElement | null>(null);
  const limitReached = turnCount >= maxTurns;

  useEffect(() => {
    scrollEndRef.current?.scrollIntoView({
      behavior: "smooth",
      block: "nearest",
    });
  }, [conversation.length, refining]);

  const submitInstruction = (text: string) => {
    const trimmed = text.trim();
    if (!trimmed || refining || disabled || limitReached) return;
    setDraft("");
    void onRefine(trimmed);
  };

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    submitInstruction(draft);
  };

  const handleKeyDown = (event: KeyboardEvent<HTMLTextAreaElement>) => {
    if ((event.metaKey || event.ctrlKey) && event.key === "Enter") {
      event.preventDefault();
      submitInstruction(draft);
    }
  };

  return (
    <section
      aria-label="Refine folder structure with AI"
      className="flex flex-col rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] shadow-[var(--shadow-card)]"
    >
      <header className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-4 py-3">
        <div className="flex items-center gap-2">
          <div className="flex h-6 w-6 items-center justify-center rounded-lg bg-[var(--status-violet-soft)] text-[var(--status-violet)]">
            <Sparkles className="h-3.5 w-3.5" />
          </div>
          <div>
            <h3 className="text-[13px] font-semibold text-[var(--text-primary)]">
              Refine Folder Structure
            </h3>
            <p className="text-[11px] text-[var(--text-muted)]">
              Changes stay in preview until you approve &amp; apply.
            </p>
          </div>
        </div>
        <div className="flex items-center gap-1.5">
          {redactedCount > 0 && (
            <Badge variant="success">
              <ShieldCheck className="h-3 w-3" />
              {redactedCount} Protected
            </Badge>
          )}
          <Badge variant="neutral">
            Turn {turnCount} / {maxTurns}
          </Badge>
        </div>
      </header>

      {/* Conversation History */}
      <div className="dap-scroll max-h-72 space-y-2.5 overflow-y-auto overscroll-contain px-4 py-3">
        {conversation.length === 0 ? (
          <p className="text-xs text-[var(--text-muted)]">
            Ask the AI to regroup folders, change nesting depth, rename buckets,
            or leave specific files untouched.
          </p>
        ) : (
          conversation.map((turn) => {
            const isUser = turn.role === "user";
            return (
              <div
                key={turn.turnId}
                className={cn(
                  "flex items-start gap-2.5",
                  isUser ? "justify-end" : "justify-start",
                )}
              >
                {!isUser && (
                  <div className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-full border border-[var(--status-violet-border)] bg-[var(--status-violet-soft)] text-[var(--status-violet)]">
                    <Sparkles className="h-3 w-3" />
                  </div>
                )}
                <div
                  className={cn(
                    "max-w-[85%] space-y-1.5 rounded-xl px-3 py-2 text-xs leading-relaxed",
                    isUser
                      ? "bg-[var(--accent-primary)] text-white"
                      : "border border-[var(--border-subtle)] bg-[var(--bg-canvas)] text-[var(--text-primary)]",
                  )}
                >
                  <p className="whitespace-pre-wrap">{turn.message}</p>
                  {!isUser && turn.diffSummary?.summaryText && (
                    <div className="inline-flex items-center rounded-md border border-[var(--border-default)] bg-[var(--bg-surface)] px-2 py-0.5 text-[11px] font-medium text-[var(--text-secondary)]">
                      {turn.diffSummary.summaryText}
                    </div>
                  )}
                </div>
                {isUser && (
                  <div className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-full border border-[var(--border-default)] bg-[var(--bg-canvas)] text-[var(--text-secondary)]">
                    <User className="h-3 w-3" />
                  </div>
                )}
              </div>
            );
          })
        )}

        {refining && (
          <div className="flex items-center gap-2 rounded-xl border border-[var(--status-violet-border)] bg-[var(--status-violet-soft)] px-3 py-2 text-xs text-[var(--text-primary)]">
            <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--status-violet)]" />
            <span>Updating proposed folder structure…</span>
          </div>
        )}
        <div ref={scrollEndRef} />
      </div>

      {/* Quick AI Suggestion Pills */}
      {suggestions.length > 0 && !limitReached && (
        <div className="flex flex-wrap items-center gap-1.5 border-t border-[var(--border-subtle)] bg-[var(--bg-canvas)]/60 px-4 py-2">
          <span className="text-[11px] font-medium text-[var(--text-muted)]">
            Quick refine:
          </span>
          {suggestions.slice(0, 4).map((pill) => (
            <button
              key={pill}
              type="button"
              disabled={refining || disabled}
              onClick={() => submitInstruction(pill)}
              className="rounded-full border border-[var(--border-default)] bg-[var(--bg-surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--text-secondary)] transition-colors hover:border-[var(--accent-primary)] hover:text-[var(--text-primary)] disabled:opacity-50 cursor-pointer"
            >
              {pill}
            </button>
          ))}
        </div>
      )}

      {/* Error Banner — rich animated fallback on AI rate limits / 503s */}
      {refineError &&
        (isAiModelError({ message: refineError }) ? (
          <div className="mx-4 mt-2">
            <AiErrorFallbackCard
              compact
              error={{
                code:
                  refineError.toLowerCase().includes("429") ||
                  refineError.toLowerCase().includes("rate limit")
                    ? "MODEL_RATE_LIMITED"
                    : "MODEL_UNAVAILABLE",
                message: refineError,
              }}
            />
          </div>
        ) : (
          <div
            role="alert"
            className="mx-4 mt-2 flex items-start gap-2 rounded-xl border border-[var(--status-danger-border)] bg-[var(--status-danger-soft)] px-3 py-2 text-xs text-[var(--text-primary)]"
          >
            <AlertCircle className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--status-danger)]" />
            <span>{refineError}</span>
          </div>
        ))}

      {/* Refinement Input Bar */}
      <form
        onSubmit={handleSubmit}
        className="flex items-end gap-2 border-t border-[var(--border-subtle)] p-3"
      >
        <textarea
          rows={2}
          value={draft}
          onChange={(event) => setDraft(event.target.value)}
          onKeyDown={handleKeyDown}
          disabled={refining || disabled || limitReached}
          placeholder={
            limitReached
              ? "Maximum refinement turns reached — approve the plan or start a new run."
              : "Tell AI how to adjust folders (e.g. 'Group tax PDFs in Finance/2025, leave installers untouched')… (⌘↵)"
          }
          aria-label="Folder structure refinement instruction"
          className="min-h-[44px] flex-1 resize-none rounded-xl border border-[var(--border-default)] bg-[var(--bg-input)] px-3 py-2 text-xs text-[var(--text-primary)] placeholder:text-[var(--text-muted)] focus-visible:border-[var(--accent-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-soft)] disabled:opacity-50"
        />
        <Button
          type="submit"
          size="sm"
          variant="primary"
          disabled={!draft.trim() || refining || disabled || limitReached}
          className="h-9 px-3"
        >
          {refining ? (
            <Loader2 className="h-3.5 w-3.5 animate-spin" />
          ) : (
            <Send className="h-3.5 w-3.5" />
          )}
          Refine
        </Button>
      </form>
    </section>
  );
}
