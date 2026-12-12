import { invoke } from "@tauri-apps/api/core";

export type ModelLocality = "CLOUD" | "LOCAL";
export type ModelTier = "RECOMMENDED" | "SUPPORTED" | "EXPERIMENTAL";
export type ModelCapability =
  "TEXT" | "STRUCTURED_OUTPUT" | "VISION" | "TOOL_CALLING" | "LONG_CONTEXT";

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
}

export interface ModelConfigResponse {
  active: ConfiguredProviderSummary | null;
  configuredProviders: ConfiguredProviderSummary[];
}

export interface SaveModelConfigPayload {
  providerId: string;
  modelId: string;
  baseUrl?: string | null;
  apiKey?: string | null;
  activate: boolean;
  privacyAcknowledged: boolean;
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
