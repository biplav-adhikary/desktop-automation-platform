import { invoke } from "@tauri-apps/api/core";
import { listen, type UnlistenFn } from "@tauri-apps/api/event";

export type BackendLifecycleState =
  "Starting" | "Healthy" | "Unhealthy" | "Stopped" | "Error";

export interface HealthDetails {
  status: string;
  service: string;
  version: string;
  timestamp: string;
}

export interface BackendStatusSnapshot {
  state: BackendLifecycleState;
  port: number | null;
  managedProcess: boolean;
  lastCheckedAt: string | null;
  health: HealthDetails | null;
  error: string | null;
}

export const BACKEND_STATUS_CHANGED_EVENT = "backend://status-changed";

export function isTauriRuntime(): boolean {
  return typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;
}

export async function getBackendStatus(): Promise<BackendStatusSnapshot> {
  return invoke<BackendStatusSnapshot>("get_backend_status");
}

export async function checkBackendHealth(): Promise<BackendStatusSnapshot> {
  return invoke<BackendStatusSnapshot>("check_backend_health");
}

export async function restartBackend(): Promise<BackendStatusSnapshot> {
  return invoke<BackendStatusSnapshot>("restart_backend");
}

export async function subscribeBackendStatus(
  onStatus: (snapshot: BackendStatusSnapshot) => void,
): Promise<UnlistenFn> {
  return listen<BackendStatusSnapshot>(
    BACKEND_STATUS_CHANGED_EVENT,
    (event) => {
      onStatus(event.payload);
    },
  );
}
