import type {
  BackendLifecycleState,
  BackendStatusSnapshot,
} from "../api/backendClient";

interface ConnectionStatusPanelProps {
  status: BackendStatusSnapshot | null;
  loading: boolean;
  actionPending: boolean;
  ipcError: string | null;
  tauriAvailable: boolean;
  onRefresh: () => void;
  onRestart: () => void;
}

const STATE_LABELS: Record<BackendLifecycleState, string> = {
  Starting: "Starting",
  Healthy: "Connected",
  Unhealthy: "Unhealthy",
  Stopped: "Stopped",
  Error: "Error",
};

const STATE_TONES: Record<BackendLifecycleState, string> = {
  Starting: "badge--warn",
  Healthy: "badge--ok",
  Unhealthy: "badge--warn",
  Stopped: "badge--neutral",
  Error: "badge--error",
};

export function ConnectionStatusPanel({
  status,
  loading,
  actionPending,
  ipcError,
  tauriAvailable,
  onRefresh,
  onRestart,
}: ConnectionStatusPanelProps) {
  if (!tauriAvailable) {
    return (
      <section className="panel" aria-label="Backend connection status">
        <div className="panel__header">
          <h2>Local Orchestrator</h2>
          <span className="badge badge--neutral">Browser Preview</span>
        </div>
        <p className="muted">
          Tauri desktop runtime was not detected. Launch with{" "}
          <code>pnpm dev:tauri</code> to start and monitor the local Spring Boot
          orchestrator.
        </p>
      </section>
    );
  }

  if (loading && !status) {
    return (
      <section className="panel" aria-label="Backend connection status">
        <div className="panel__header">
          <h2>Local Orchestrator</h2>
          <span className="badge badge--warn">Initializing</span>
        </div>
        <p className="muted">Querying local orchestration runtime status...</p>
      </section>
    );
  }

  const badgeLabel = status ? STATE_LABELS[status.state] : "Unknown";
  const badgeTone = status ? STATE_TONES[status.state] : "badge--neutral";

  return (
    <section className="panel" aria-label="Backend connection status">
      <div className="panel__header">
        <div>
          <h2>Local Orchestrator</h2>
          <p className="muted">Loopback Spring Boot runtime managed by Tauri</p>
        </div>
        <span className={`badge ${badgeTone}`}>{badgeLabel}</span>
      </div>

      {ipcError ? (
        <div className="alert alert--error" role="alert">
          {ipcError}
        </div>
      ) : null}

      {status?.error ? (
        <div className="alert alert--error" role="alert">
          {status.error}
        </div>
      ) : null}

      {status ? (
        <dl className="status-grid">
          <div>
            <dt>Endpoint</dt>
            <dd>{status.port ? `127.0.0.1:${status.port}` : "Pending"}</dd>
          </div>
          <div>
            <dt>Process Mode</dt>
            <dd>
              {status.managedProcess
                ? "Managed by Tauri"
                : "External Dev Process"}
            </dd>
          </div>
          <div>
            <dt>Service</dt>
            <dd>{status.health?.service ?? "—"}</dd>
          </div>
          <div>
            <dt>Version</dt>
            <dd>{status.health?.version ?? "—"}</dd>
          </div>
          <div>
            <dt>Last Check</dt>
            <dd>{status.lastCheckedAt ?? "—"}</dd>
          </div>
          <div>
            <dt>Reported Health</dt>
            <dd>{status.health?.status ?? "—"}</dd>
          </div>
        </dl>
      ) : (
        <p className="muted">No backend status has been reported yet.</p>
      )}

      <div className="panel__actions">
        <button
          type="button"
          className="btn"
          onClick={onRefresh}
          disabled={actionPending}
        >
          {actionPending ? "Checking..." : "Check Health"}
        </button>
        <button
          type="button"
          className="btn btn--secondary"
          onClick={onRestart}
          disabled={actionPending}
        >
          Restart Backend
        </button>
      </div>
    </section>
  );
}
