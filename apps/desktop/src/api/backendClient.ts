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

export interface CapabilityDescriptorDto {
  id: string;
  strategy: "HEADLESS" | "ACCESSIBILITY" | "VISUAL" | "OBSERVATION";
  requiresControlLock: boolean;
  effectClass: "READ" | "WRITE" | "ACT" | "CONTROL";
  description: string;
}

export interface EnginePermissionsDto {
  platform?: string;
  accessibilityGranted?: boolean;
  screenRecordingGranted?: boolean;
  accessibilitySettingsUri?: string | null;
  screenRecordingSettingsUri?: string | null;
}

export interface ControlLockStatusDto {
  locked: boolean;
  executionId: string | null;
  reason: string | null;
  interrupted: boolean;
  expiresInMs: number | null;
}

export interface EngineStatusDto {
  nativeConnected: boolean;
  permissions: EnginePermissionsDto;
  controlLock: ControlLockStatusDto;
  capabilities: CapabilityDescriptorDto[];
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

export async function getEngineStatus(): Promise<EngineStatusDto> {
  return invoke<EngineStatusDto>("get_engine_status");
}

export type PermissionSettingsKind = "accessibility" | "screen_recording";

export async function interruptControlLock(): Promise<ControlLockStatusDto> {
  return invoke<ControlLockStatusDto>("interrupt_control_lock");
}

export async function openPermissionSettings(
  permission: PermissionSettingsKind,
): Promise<void> {
  return invoke<void>("open_permission_settings", { permission });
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
