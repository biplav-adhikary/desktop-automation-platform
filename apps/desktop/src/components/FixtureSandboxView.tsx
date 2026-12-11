import { useState } from "react";

/** Deterministic local UI fixture for Accessibility and Visual interaction smoke tests. */
export function FixtureSandboxView() {
  const [note, setNote] = useState("initial");
  const [confirmed, setConfirmed] = useState(false);
  const [savedCount, setSavedCount] = useState(0);

  return (
    <section className="panel" aria-label="Execution Engine Test Fixture">
      <div className="panel__header">
        <div>
          <h2>Execution Engine Test Fixture</h2>
          <p className="muted">
            Controlled controls for Accessibility and verification testing
          </p>
        </div>
        <span className="badge badge--neutral">Fixture Mode</span>
      </div>

      <div className="fixture-form">
        <label className="fixture-field">
          <span>Notes</span>
          <input
            type="text"
            aria-label="Notes"
            value={note}
            onChange={(e) => setNote(e.target.value)}
          />
        </label>

        <label className="fixture-field">
          <span>Secret Password (Must remain protected)</span>
          <input
            type="password"
            aria-label="Password"
            defaultValue="secret-value"
          />
        </label>

        <label className="fixture-checkbox">
          <input
            type="checkbox"
            aria-label="Confirm"
            checked={confirmed}
            onChange={(e) => setConfirmed(e.target.checked)}
          />
          <span>Confirm action</span>
        </label>

        <div className="panel__actions">
          <button
            type="button"
            className="btn"
            onClick={() => setSavedCount((c) => c + 1)}
          >
            Save Fixture
          </button>
        </div>

        <p className="muted" data-testid="fixture-status">
          Saved count: {savedCount} | Confirmed: {confirmed ? "yes" : "no"} |
          Note: {note}
        </p>
      </div>
    </section>
  );
}
