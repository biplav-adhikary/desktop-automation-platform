import { invoke } from "@tauri-apps/api/core";

export type ModelLocality = "CLOUD" | "LOCAL";
export type ModelTier = "RECOMMENDED" | "SUPPORTED" | "EXPERIMENTAL";
export type ModelCapability =
  "TEXT" | "STRUCTURED_OUTPUT" | "VISION" | "TOOL_CALLING" | "LONG_CONTEXT";

export type BiometryKind =
  "touch_id" | "face_id" | "optic_id" | "windows_hello" | "none";

export interface CredentialSessionStatus {
  unlocked: boolean;
  biometryType: BiometryKind;
  biometryAvailable: boolean;
  deviceAuthAvailable: boolean;
  cachedKeyCount: number;
  storageMode: string;
}

export interface UnlockCredentialSessionPayload {
  reason?: string | null;
  secretRef?: string | null;
}

export interface ModelDescriptor {
  providerId: string;
  modelId: string;
  displayName: string;
  capabilities: ModelCapability[];
  contextWindowTokens: number;
  locality: ModelLocality;
  tier: ModelTier;
  costHint: string;
  privacyNote: string;
}

export interface ProviderDescriptor {
  providerId: string;
  displayName: string;
  description: string;
  locality: ModelLocality;
  requiresApiKey: boolean;
  defaultBaseUrl?: string | null;
  privacyDisclosure: string;
  models: ModelDescriptor[];
}

export interface ApiKeySummary {
  id: string;
  providerId: string;
  label: string;
  keyHint: string;
  secretRef: string;
  isDefault: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface ConfiguredProviderSummary {
  providerId: string;
  displayName: string;
  modelId: string;
  locality: ModelLocality;
  baseUrl?: string | null;
  requiresApiKey: boolean;
  hasApiKey: boolean;
  active: boolean;
  privacyAcknowledged: boolean;
  privacyAcknowledgedAt?: string | null;
  updatedAt: string;
  defaultKeyId?: string | null;
  defaultKeyLabel?: string | null;
  defaultKeyHint?: string | null;
  activeSecretRef?: string | null;
  apiKeys?: ApiKeySummary[];
}

export interface ModelConfigResponse {
  active: ConfiguredProviderSummary | null;
  configuredProviders: ConfiguredProviderSummary[];
  apiKeys?: ApiKeySummary[];
}

export interface SaveModelConfigPayload {
  providerId: string;
  modelId: string;
  baseUrl?: string | null;
  apiKey?: string | null;
  keyLabel?: string | null;
  activate: boolean;
  privacyAcknowledged: boolean;
}

export interface AddModelApiKeyPayload {
  providerId: string;
  label: string;
  apiKey: string;
  makeDefault: boolean;
}

export interface RenameModelApiKeyPayload {
  keyId: string;
  label: string;
}

export interface TestModelConnectionPayload {
  providerId: string;
  modelId?: string | null;
  baseUrl?: string | null;
}

export interface ModelConnectionTestResult {
  reachable: boolean;
  providerId: string;
  modelId: string;
  locality: ModelLocality;
  latencyMs: number;
  errorCode?: string | null;
  message: string;
  recoveryHint?: string | null;
}

export async function getCredentialSessionStatus(): Promise<CredentialSessionStatus> {
  return invoke<CredentialSessionStatus>("get_credential_session_status");
}

export async function unlockCredentialSession(
  payload?: UnlockCredentialSessionPayload,
): Promise<CredentialSessionStatus> {
  return invoke<CredentialSessionStatus>("unlock_credential_session", {
    payload: payload ?? null,
  });
}

export async function lockCredentialSession(): Promise<CredentialSessionStatus> {
  return invoke<CredentialSessionStatus>("lock_credential_session");
}

export async function getModelCatalog(): Promise<ProviderDescriptor[]> {
  return invoke<ProviderDescriptor[]>("get_model_catalog");
}

export async function getModelConfig(): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("get_model_config");
}

export async function saveModelConfig(
  payload: SaveModelConfigPayload,
): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("save_model_config", { payload });
}

export async function addModelApiKey(
  payload: AddModelApiKeyPayload,
): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("add_model_api_key", { payload });
}

export async function renameModelApiKey(
  payload: RenameModelApiKeyPayload,
): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("rename_model_api_key", { payload });
}

export async function setDefaultModelApiKey(
  keyId: string,
): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("set_default_model_api_key", { keyId });
}

export async function deleteModelApiKey(
  keyId: string,
): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("delete_model_api_key", { keyId });
}

export async function deleteModelKey(
  providerId: string,
): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("delete_model_key", { providerId });
}

export async function deleteModelConfig(
  providerId: string,
): Promise<ModelConfigResponse> {
  return invoke<ModelConfigResponse>("delete_model_config", { providerId });
}

export async function testModelConnection(
  payload: TestModelConnectionPayload,
): Promise<ModelConnectionTestResult> {
  return invoke<ModelConnectionTestResult>("test_model_connection", {
    payload,
  });
}
