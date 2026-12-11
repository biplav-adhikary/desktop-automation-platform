import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

/** Deterministic local UI fixture for Accessibility and Visual interaction smoke tests. */
export function FixtureSandboxView() {
  const [note, setNote] = useState("initial");
  const [confirmed, setConfirmed] = useState(false);
  const [savedCount, setSavedCount] = useState(0);

  return (
    <section
      aria-label="Execution Engine Test Fixture"
      className="space-y-5 rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-6 shadow-[var(--shadow-inset)]"
    >
      <div className="flex items-start justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-[var(--text-primary)]">
            Execution Engine Test Fixture
          </h2>
          <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
            Controlled controls for Accessibility and verification testing
          </p>
        </div>
        <Badge variant="neutral">Fixture Mode</Badge>
      </div>

      <div className="space-y-4">
        <label className="block space-y-1.5 text-xs font-medium text-[var(--text-primary)]">
          <span>Notes</span>
          <Input
            type="text"
            aria-label="Notes"
            value={note}
            onChange={(event) => setNote(event.target.value)}
          />
        </label>

        <label className="block space-y-1.5 text-xs font-medium text-[var(--text-primary)]">
          <span>Secret Password (Must remain protected)</span>
          <Input
            type="password"
            aria-label="Password"
            defaultValue="secret-value"
          />
        </label>

        <label className="flex items-center gap-2 text-xs text-[var(--text-primary)] cursor-pointer">
          <input
            type="checkbox"
            aria-label="Confirm"
            checked={confirmed}
            onChange={(event) => setConfirmed(event.target.checked)}
            className="h-4 w-4 rounded accent-[var(--accent-primary)]"
          />
          <span>Confirm action</span>
        </label>

        <div>
          <Button
            type="button"
            variant="primary"
            onClick={() => setSavedCount((c) => c + 1)}
          >
            Save Fixture
          </Button>
        </div>

        <p
          className="font-mono text-xs text-[var(--text-muted)]"
          data-testid="fixture-status"
        >
          Saved count: {savedCount} | Confirmed: {confirmed ? "yes" : "no"} |
          Note: {note}
        </p>
      </div>
    </section>
  );
}
