import { useCallback, useEffect, useState } from "react";
import {
  checkBackendHealth,
  getBackendStatus,
  getEngineStatus,
  interruptControlLock,
  isTauriRuntime,
  restartBackend,
  subscribeBackendStatus,
  type BackendStatusSnapshot,
  type EngineStatusDto,
} from "./api/backendClient";
import { ConnectionStatusPanel } from "./components/ConnectionStatusPanel";
import { EngineReadinessPanel } from "./components/EngineReadinessPanel";
import { FixtureSandboxView } from "./components/FixtureSandboxView";

export function App() {
  const tauriAvailable = isTauriRuntime();
  const isFixtureMode =
    typeof window !== "undefined" &&
    new URLSearchParams(window.location.search).get("fixture") === "1";

  const [status, setStatus] = useState<BackendStatusSnapshot | null>(null);
  const [loading, setLoading] = useState<boolean>(tauriAvailable);
  const [actionPending, setActionPending] = useState<boolean>(false);
  const [ipcError, setIpcError] = useState<string | null>(null);

  const [engineStatus, setEngineStatus] = useState<EngineStatusDto | null>(
    null,
  );
  const [engineLoading, setEngineLoading] = useState<boolean>(false);
  const [engineError, setEngineError] = useState<string | null>(null);

  const refreshEngineStatus = useCallback(async () => {
    setEngineLoading(true);
    setEngineError(null);
    try {
      const next = await getEngineStatus();
      setEngineStatus(next);
    } catch (err) {
      setEngineError(err instanceof Error ? err.message : String(err));
    } finally {
      setEngineLoading(false);
    }
  }, []);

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

  const backendHealthy = status?.state === "Healthy";

  useEffect(() => {
    if (tauriAvailable && backendHealthy && !engineStatus && !engineLoading) {
      void refreshEngineStatus();
    }
  }, [
    tauriAvailable,
    backendHealthy,
    engineStatus,
    engineLoading,
    refreshEngineStatus,
  ]);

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
      setEngineStatus(null);
    } catch (err) {
      setIpcError(err instanceof Error ? err.message : String(err));
    } finally {
      setActionPending(false);
    }
  }, []);

  const handleInterruptControlLock = useCallback(async () => {
    try {
      const updatedLock = await interruptControlLock();
      setEngineStatus((prev) =>
        prev ? { ...prev, controlLock: updatedLock } : prev,
      );
    } catch (err) {
      setEngineError(err instanceof Error ? err.message : String(err));
    }
  }, []);

  if (isFixtureMode) {
    return (
      <main className="app-shell">
        <FixtureSandboxView />
      </main>
    );
  }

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

      <EngineReadinessPanel
        engineStatus={engineStatus}
        loading={engineLoading}
        error={engineError}
        tauriAvailable={tauriAvailable}
        backendHealthy={backendHealthy}
        onRefresh={refreshEngineStatus}
        onInterruptControlLock={handleInterruptControlLock}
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
