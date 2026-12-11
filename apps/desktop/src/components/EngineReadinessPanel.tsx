import type { EngineStatusDto } from "../api/backendClient";

interface EngineReadinessPanelProps {
  engineStatus: EngineStatusDto | null;
  loading: boolean;
  error: string | null;
  tauriAvailable: boolean;
  backendHealthy: boolean;
  onRefresh: () => void;
  onInterruptControlLock: () => void;
}

export function EngineReadinessPanel({
  engineStatus,
  loading,
  error,
  tauriAvailable,
  backendHealthy,
  onRefresh,
  onInterruptControlLock,
}: EngineReadinessPanelProps) {
  if (!tauriAvailable) {
    return null;
  }

  const locked = engineStatus?.controlLock?.locked ?? false;
  const accessibilityOk =
    engineStatus?.permissions?.accessibilityGranted ?? false;
  const screenRecordingOk =
    engineStatus?.permissions?.screenRecordingGranted ?? false;

  return (
    <section className="panel" aria-label="Desktop Execution Engine status">
      <div className="panel__header">
        <div>
          <h2>Desktop Execution Engine</h2>
          <p className="muted">
            Headless, Accessibility, and lock-gated Visual capabilities via
            Spring Boot ↔ Rust
          </p>
        </div>
        <span
          className={`badge ${
            engineStatus?.nativeConnected ? "badge--ok" : "badge--neutral"
          }`}
        >
          {engineStatus?.nativeConnected ? "Native Ready" : "Waiting"}
        </span>
      </div>

      {error ? (
        <div className="alert alert--error" role="alert">
          {error}
        </div>
      ) : null}

      {locked ? (
        <div className="alert alert--warn" role="status">
          <strong>Desktop Control Active:</strong>{" "}
          {engineStatus?.controlLock?.reason ??
            "Interactive execution in progress"}
          <div className="panel__actions" style={{ marginTop: "0.5rem" }}>
            <button
              type="button"
              className="btn btn--danger"
              onClick={onInterruptControlLock}
            >
              Stop Interactive Control
            </button>
          </div>
        </div>
      ) : null}

      {engineStatus ? (
        <>
          <dl className="status-grid">
            <div>
              <dt>Native Platform</dt>
              <dd>{engineStatus.permissions.platform ?? "—"}</dd>
            </div>
            <div>
              <dt>Accessibility Permission</dt>
              <dd>{accessibilityOk ? "Granted" : "Not Granted"}</dd>
            </div>
            <div>
              <dt>Screen Recording</dt>
              <dd>{screenRecordingOk ? "Granted" : "Not Granted"}</dd>
            </div>
            <div>
              <dt>Registered Capabilities</dt>
              <dd>{engineStatus.capabilities.length}</dd>
            </div>
          </dl>

          {engineStatus.capabilities.length > 0 ? (
            <details className="capability-details">
              <summary>
                View registered capabilities ({engineStatus.capabilities.length}
                )
              </summary>
              <ul className="capability-list">
                {engineStatus.capabilities.map((cap) => (
                  <li key={cap.id} className="capability-item">
                    <div>
                      <code>{cap.id}</code>
                      <p className="muted">{cap.description}</p>
                    </div>
                    <div className="capability-tags">
                      <span className="badge badge--neutral">
                        {cap.strategy}
                      </span>
                      {cap.requiresControlLock ? (
                        <span className="badge badge--warn">Control Lock</span>
                      ) : null}
                    </div>
                  </li>
                ))}
              </ul>
            </details>
          ) : null}
        </>
      ) : (
        <p className="muted">
          {loading
            ? "Loading native execution engine diagnostics..."
            : backendHealthy
              ? "Click Refresh Engine Status to inspect native readiness."
              : "Waiting for Spring Boot orchestrator to become healthy."}
        </p>
      )}

      <div className="panel__actions">
        <button
          type="button"
          className="btn btn--secondary"
          onClick={onRefresh}
          disabled={!backendHealthy || loading}
        >
          {loading ? "Refreshing..." : "Refresh Engine Status"}
        </button>
      </div>
    </section>
  );
}
