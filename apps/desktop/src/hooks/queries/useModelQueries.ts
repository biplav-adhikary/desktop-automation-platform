import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  addModelApiKey,
  deleteModelApiKey,
  deleteModelConfig,
  deleteModelKey,
  getCredentialSessionStatus,
  getModelCatalog,
  getModelConfig,
  lockCredentialSession,
  renameModelApiKey,
  saveModelConfig,
  setDefaultModelApiKey,
  testModelConnection,
  unlockCredentialSession,
  type AddModelApiKeyPayload,
  type RenameModelApiKeyPayload,
  type SaveModelConfigPayload,
  type TestModelConnectionPayload,
  type UnlockCredentialSessionPayload,
} from "@/api/modelClient";
import { queryKeys } from "@/lib/queryClient";

export function useModelCatalogQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.models.catalog,
    queryFn: getModelCatalog,
    enabled,
    staleTime: 60_000,
  });
}

export function useModelConfigQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.models.config,
    queryFn: getModelConfig,
    enabled,
    staleTime: 60_000,
    retry: 0,
  });
}

export function useCredentialSessionStatusQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.models.sessionStatus,
    queryFn: getCredentialSessionStatus,
    enabled,
    staleTime: 60_000,
    retry: 0,
  });
}

export function useUnlockCredentialSessionMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload?: UnlockCredentialSessionPayload) =>
      unlockCredentialSession(payload),
    onSuccess: (status) => {
      queryClient.setQueryData(queryKeys.models.sessionStatus, status);
    },
  });
}

export function useLockCredentialSessionMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => lockCredentialSession(),
    onSuccess: (status) => {
      queryClient.setQueryData(queryKeys.models.sessionStatus, status);
    },
  });
}

export function useSaveModelConfigMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: SaveModelConfigPayload) => saveModelConfig(payload),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
    },
  });
}

export function useAddModelApiKeyMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: AddModelApiKeyPayload) => addModelApiKey(payload),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
    },
  });
}

export function useRenameModelApiKeyMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: RenameModelApiKeyPayload) =>
      renameModelApiKey(payload),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
    },
  });
}

export function useSetDefaultModelApiKeyMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (keyId: string) => setDefaultModelApiKey(keyId),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
    },
  });
}

export function useDeleteModelApiKeyMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (keyId: string) => deleteModelApiKey(keyId),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
      // Deleting any key immediately purges and re-locks the Rust session cache.
      void queryClient.invalidateQueries({
        queryKey: queryKeys.models.sessionStatus,
      });
    },
  });
}

export function useDeleteModelKeyMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (providerId: string) => deleteModelKey(providerId),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
      void queryClient.invalidateQueries({
        queryKey: queryKeys.models.sessionStatus,
      });
    },
  });
}

export function useDeleteModelConfigMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (providerId: string) => deleteModelConfig(providerId),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
      void queryClient.invalidateQueries({
        queryKey: queryKeys.models.sessionStatus,
      });
    },
  });
}

export function useTestModelConnectionMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: TestModelConnectionPayload) =>
      testModelConnection(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({
        queryKey: queryKeys.models.sessionStatus,
      });
    },
  });
}
