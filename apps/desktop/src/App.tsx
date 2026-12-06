import { useCallback, useEffect, useState } from "react";
import {
  checkBackendHealth,
  getBackendStatus,
  isTauriRuntime,
  restartBackend,
  subscribeBackendStatus,
  type BackendStatusSnapshot,
} from "./api/backendClient";
import { ConnectionStatusPanel } from "./components/ConnectionStatusPanel";

export function App() {
  const tauriAvailable = isTauriRuntime();
  const [status, setStatus] = useState<BackendStatusSnapshot | null>(null);
  const [loading, setLoading] = useState<boolean>(tauriAvailable);
  const [actionPending, setActionPending] = useState<boolean>(false);
  const [ipcError, setIpcError] = useState<string | null>(null);

  useEffect(() => {
    if (!tauriAvailable) {
      return;
    }

    let cancelled = false;
    let unlisten: (() => void) | undefined;

    void (async () => {
      try {
        unlisten = await subscribeBackendStatus((snapshot) => {
          if (!cancelled) {
            setStatus(snapshot);
            setIpcError(null);
            setLoading(false);
          }
        });
        const initial = await getBackendStatus();
        if (!cancelled) {
          setStatus(initial);
          setIpcError(null);
        }
      } catch (err) {
        if (!cancelled) {
          setIpcError(err instanceof Error ? err.message : String(err));
        }
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    })();

    return () => {
      cancelled = true;
      unlisten?.();
    };
  }, [tauriAvailable]);

  const handleRefresh = useCallback(async () => {
    setActionPending(true);
    setIpcError(null);
    try {
      const updated = await checkBackendHealth();
      setStatus(updated);
    } catch (err) {
      setIpcError(err instanceof Error ? err.message : String(err));
    } finally {
      setActionPending(false);
    }
  }, []);

  const handleRestart = useCallback(async () => {
    setActionPending(true);
    setIpcError(null);
    try {
      const updated = await restartBackend();
      setStatus(updated);
    } catch (err) {
      setIpcError(err instanceof Error ? err.message : String(err));
    } finally {
      setActionPending(false);
    }
  }, []);

  return (
    <main className="app-shell">
      <header className="app-header">
        <div>
          <p className="eyebrow">Local-First Workflow Foundation</p>
          <h1>Desktop Automation Platform</h1>
        </div>
      </header>

      <ConnectionStatusPanel
        status={status}
        loading={loading}
        actionPending={actionPending}
        ipcError={ipcError}
        tauriAvailable={tauriAvailable}
        onRefresh={handleRefresh}
        onRestart={handleRestart}
      />

      <section className="panel panel--muted" aria-label="Workflow workspace">
        <h2>Workflow Catalogue</h2>
        <p className="muted">
          Foundation scaffold ready. Reusable deterministic, AI-powered, and
          hybrid workflows will appear here in upcoming milestones.
        </p>
      </section>
    </main>
  );
}

export default App;
