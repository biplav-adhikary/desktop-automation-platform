import {
  createContext,
  type ReactNode,
  useCallback,
  useContext,
  useMemo,
  useRef,
  useState,
} from "react";
import type {
  AddModelApiKeyPayload,
  ApiKeySummary,
  ConfiguredProviderSummary,
  CredentialSessionStatus,
  ModelConfigResponse,
  ModelConnectionTestResult,
  ProviderDescriptor,
  RenameModelApiKeyPayload,
  SaveModelConfigPayload,
  TestModelConnectionPayload,
} from "@/api/modelClient";
import {
  useAddModelApiKeyMutation,
  useCredentialSessionStatusQuery,
  useDeleteModelApiKeyMutation,
  useLockCredentialSessionMutation,
  useModelCatalogQuery,
  useModelConfigQuery,
  useRenameModelApiKeyMutation,
  useSaveModelConfigMutation,
  useSetDefaultModelApiKeyMutation,
  useTestModelConnectionMutation,
  useUnlockCredentialSessionMutation,
} from "@/hooks/queries/useModelQueries";

export interface EnsureUnlockOptions {
  reason: string;
  providerId?: string;
  secretRef?: string | null;
  requiresApiKey?: boolean;
}

export interface ModelConfigContextValue {
  catalog: ProviderDescriptor[];
  config: ModelConfigResponse | null;
  activeModel: ConfiguredProviderSummary | null;
  allApiKeys: ApiKeySummary[];
  loading: boolean;
  sessionStatus: CredentialSessionStatus | null;
  unlockingSession: boolean;
  lockingSession: boolean;
  savingConfig: boolean;
  managingKeys: boolean;
  testingConnection: boolean;
  error: string | null;
  authNotice: string | null;
  testResult: ModelConnectionTestResult | null;
  testError: string | null;
  clearAuthNotice: () => void;
  getProviderDescriptor: (providerId: string) => ProviderDescriptor | null;
  resolveModelDisplayName: (providerId: string, modelId: string) => string;
  getProviderKeys: (providerId: string) => ApiKeySummary[];
  getDefaultKeyForProvider: (providerId: string) => ApiKeySummary | null;
  ensureCredentialsUnlocked: (options: EnsureUnlockOptions) => Promise<boolean>;
  lockSession: () => Promise<void>;
  saveConfig: (payload: SaveModelConfigPayload, onSuccess?: () => void) => void;
  addApiKey: (payload: AddModelApiKeyPayload, onSuccess?: () => void) => void;
  renameApiKey: (
    payload: RenameModelApiKeyPayload,
    onSuccess?: () => void,
  ) => void;
  setDefaultApiKey: (keyId: string, onSuccess?: () => void) => void;
  deleteApiKey: (keyId: string, onSuccess?: () => void) => void;
  testConnection: (payload: TestModelConnectionPayload) => Promise<void>;
}

export const ModelConfigContext = createContext<ModelConfigContextValue | null>(
  null,
);

export interface ModelConfigProviderProps {
  backendHealthy: boolean;
  tauriAvailable: boolean;
  children: ReactNode;
}

/**
 * Centralized React provider for AI model providers, user-named API keys, and lazy biometric
 * (Touch ID) session unlocking.
 *
 * Optimization & UX guarantees (Spec 0008):
 * - Fetches catalog, SQLite model config, and non-interactive biometric status cleanly once.
 * - Never prompts OS Keychain or Touch ID on app boot or Settings navigation.
 * - Deduplicates concurrent unlock requests via an in-flight ref so React StrictMode or rapid
 *   double-clicks never display duplicate Touch ID dialogs.
 */
export function ModelConfigProvider({
  backendHealthy,
  tauriAvailable,
  children,
}: ModelConfigProviderProps) {
  const [authNotice, setAuthNotice] = useState<string | null>(null);
  const inFlightUnlockRef = useRef<Promise<boolean> | null>(null);

  const catalogQuery = useModelCatalogQuery(backendHealthy);
  const configQuery = useModelConfigQuery(backendHealthy);
  const sessionStatusQuery = useCredentialSessionStatusQuery(tauriAvailable);

  const saveConfigMutation = useSaveModelConfigMutation();
  const addKeyMutation = useAddModelApiKeyMutation();
  const renameKeyMutation = useRenameModelApiKeyMutation();
  const setDefaultKeyMutation = useSetDefaultModelApiKeyMutation();
  const deleteKeyMutation = useDeleteModelApiKeyMutation();
  const testConnectionMutation = useTestModelConnectionMutation();
  const unlockSessionMutation = useUnlockCredentialSessionMutation();
  const lockSessionMutation = useLockCredentialSessionMutation();

  const catalog = useMemo(() => catalogQuery.data ?? [], [catalogQuery.data]);
  const config = configQuery.data ?? null;
  const activeModel = config?.active ?? null;
  const sessionStatus = sessionStatusQuery.data ?? null;

  const allApiKeys = useMemo<ApiKeySummary[]>(() => {
    if (config?.apiKeys && config.apiKeys.length > 0) {
      return config.apiKeys;
    }
    const merged: ApiKeySummary[] = [];
    for (const provider of config?.configuredProviders ?? []) {
      if (provider.apiKeys) {
        merged.push(...provider.apiKeys);
      }
    }
    return merged;
  }, [config]);

  const getProviderDescriptor = useCallback(
    (providerId: string): ProviderDescriptor | null =>
      catalog.find((p) => p.providerId === providerId) ?? null,
    [catalog],
  );

  const resolveModelDisplayName = useCallback(
    (providerId: string, modelId: string): string => {
      const provider = catalog.find((p) => p.providerId === providerId);
      const match = provider?.models.find((m) => m.modelId === modelId);
      return match?.displayName ?? modelId;
    },
    [catalog],
  );

  const getProviderKeys = useCallback(
    (providerId: string): ApiKeySummary[] =>
      allApiKeys.filter((k) => k.providerId === providerId),
    [allApiKeys],
  );

  const getDefaultKeyForProvider = useCallback(
    (providerId: string): ApiKeySummary | null => {
      const keys = allApiKeys.filter((k) => k.providerId === providerId);
      return keys.find((k) => k.isDefault) ?? keys[0] ?? null;
    },
    [allApiKeys],
  );

  const clearAuthNotice = useCallback(() => setAuthNotice(null), []);

  const ensureCredentialsUnlocked = useCallback(
    async (options: EnsureUnlockOptions): Promise<boolean> => {
      if (options.requiresApiKey === false || !tauriAvailable) {
        return true;
      }
      if (sessionStatus?.unlocked) {
        setAuthNotice(null);
        return true;
      }
      if (inFlightUnlockRef.current) {
        return inFlightUnlockRef.current;
      }

      const resolvedSecretRef =
        options.secretRef ??
        (options.providerId
          ? (getDefaultKeyForProvider(options.providerId)?.secretRef ?? null)
          : (activeModel?.activeSecretRef ?? null));

      const promise = (async () => {
        try {
          setAuthNotice(null);
          await unlockSessionMutation.mutateAsync({
            reason: options.reason,
            secretRef: resolvedSecretRef,
          });
          return true;
        } catch (err) {
          const message =
            err instanceof Error
              ? err.message
              : typeof err === "string"
                ? err
                : "Biometric authorization was canceled.";
          setAuthNotice(message);
          return false;
        } finally {
          inFlightUnlockRef.current = null;
        }
      })();

      inFlightUnlockRef.current = promise;
      return promise;
    },
    [
      activeModel?.activeSecretRef,
      getDefaultKeyForProvider,
      sessionStatus?.unlocked,
      tauriAvailable,
      unlockSessionMutation,
    ],
  );

  const lockSession = useCallback(async () => {
    if (!tauriAvailable) return;
    await lockSessionMutation.mutateAsync();
  }, [lockSessionMutation, tauriAvailable]);

  const saveConfig = useCallback(
    (payload: SaveModelConfigPayload, onSuccess?: () => void) => {
      saveConfigMutation.mutate(payload, {
        onSuccess: () => onSuccess?.(),
      });
    },
    [saveConfigMutation],
  );

  const addApiKey = useCallback(
    (payload: AddModelApiKeyPayload, onSuccess?: () => void) => {
      addKeyMutation.mutate(payload, {
        onSuccess: () => onSuccess?.(),
      });
    },
    [addKeyMutation],
  );

  const renameApiKey = useCallback(
    (payload: RenameModelApiKeyPayload, onSuccess?: () => void) => {
      renameKeyMutation.mutate(payload, {
        onSuccess: () => onSuccess?.(),
      });
    },
    [renameKeyMutation],
  );

  const setDefaultApiKey = useCallback(
    (keyId: string, onSuccess?: () => void) => {
      setDefaultKeyMutation.mutate(keyId, {
        onSuccess: () => onSuccess?.(),
      });
    },
    [setDefaultKeyMutation],
  );

  const deleteApiKey = useCallback(
    (keyId: string, onSuccess?: () => void) => {
      deleteKeyMutation.mutate(keyId, {
        onSuccess: () => onSuccess?.(),
      });
    },
    [deleteKeyMutation],
  );

  const testConnection = useCallback(
    async (payload: TestModelConnectionPayload) => {
      const providerDescriptor = catalog.find(
        (p) => p.providerId === payload.providerId,
      );
      const needsKey = providerDescriptor?.requiresApiKey ?? true;
      if (needsKey) {
        const defaultKey = getDefaultKeyForProvider(payload.providerId);
        const keyName =
          defaultKey?.label ??
          `${providerDescriptor?.displayName ?? payload.providerId} API key`;
        const unlocked = await ensureCredentialsUnlocked({
          reason: `Unlock "${keyName}" to test connection to ${providerDescriptor?.displayName ?? payload.providerId}`,
          providerId: payload.providerId,
          secretRef: defaultKey?.secretRef ?? null,
          requiresApiKey: true,
        });
        if (!unlocked) {
          return;
        }
      }
      testConnectionMutation.mutate(payload);
    },
    [
      catalog,
      ensureCredentialsUnlocked,
      getDefaultKeyForProvider,
      testConnectionMutation,
    ],
  );

  const error =
    extractErrorMessage(saveConfigMutation.error) ??
    extractErrorMessage(addKeyMutation.error) ??
    extractErrorMessage(renameKeyMutation.error) ??
    extractErrorMessage(setDefaultKeyMutation.error) ??
    extractErrorMessage(deleteKeyMutation.error) ??
    null;

  const value = useMemo<ModelConfigContextValue>(
    () => ({
      catalog,
      config,
      activeModel,
      allApiKeys,
      loading: catalogQuery.isLoading || configQuery.isLoading,
      sessionStatus,
      unlockingSession: unlockSessionMutation.isPending,
      lockingSession: lockSessionMutation.isPending,
      savingConfig: saveConfigMutation.isPending,
      managingKeys:
        addKeyMutation.isPending ||
        renameKeyMutation.isPending ||
        setDefaultKeyMutation.isPending ||
        deleteKeyMutation.isPending,
      testingConnection: testConnectionMutation.isPending,
      error,
      authNotice,
      testResult: testConnectionMutation.data ?? null,
      testError: extractErrorMessage(testConnectionMutation.error),
      clearAuthNotice,
      getProviderDescriptor,
      resolveModelDisplayName,
      getProviderKeys,
      getDefaultKeyForProvider,
      ensureCredentialsUnlocked,
      lockSession,
      saveConfig,
      addApiKey,
      renameApiKey,
      setDefaultApiKey,
      deleteApiKey,
      testConnection,
    }),
    [
      activeModel,
      addApiKey,
      addKeyMutation.isPending,
      allApiKeys,
      authNotice,
      catalog,
      catalogQuery.isLoading,
      clearAuthNotice,
      getProviderDescriptor,
      resolveModelDisplayName,
      config,
      configQuery.isLoading,
      deleteApiKey,
      deleteKeyMutation.isPending,
      ensureCredentialsUnlocked,
      error,
      getDefaultKeyForProvider,
      getProviderKeys,
      lockSession,
      lockSessionMutation.isPending,
      renameApiKey,
      renameKeyMutation.isPending,
      saveConfig,
      saveConfigMutation.isPending,
      sessionStatus,
      setDefaultApiKey,
      setDefaultKeyMutation.isPending,
      testConnection,
      testConnectionMutation.data,
      testConnectionMutation.error,
      testConnectionMutation.isPending,
      unlockSessionMutation.isPending,
    ],
  );

  return (
    <ModelConfigContext.Provider value={value}>
      {children}
    </ModelConfigContext.Provider>
  );
}

export function useModelConfig(): ModelConfigContextValue {
  const ctx = useContext(ModelConfigContext);
  if (!ctx) {
    throw new Error(
      "useModelConfig must be used inside <ModelConfigProvider>.",
    );
  }
  return ctx;
}

function extractErrorMessage(error: unknown): string | null {
  if (!error) return null;
  if (error instanceof Error) return error.message;
  if (typeof error === "string") return error;
  return String(error);
}
