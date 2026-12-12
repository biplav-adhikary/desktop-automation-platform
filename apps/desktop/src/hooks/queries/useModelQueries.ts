import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  deleteModelConfig,
  deleteModelKey,
  getModelCatalog,
  getModelConfig,
  saveModelConfig,
  testModelConnection,
  type SaveModelConfigPayload,
  type TestModelConnectionPayload,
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

export function useDeleteModelKeyMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (providerId: string) => deleteModelKey(providerId),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
    },
  });
}

export function useDeleteModelConfigMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (providerId: string) => deleteModelConfig(providerId),
    onSuccess: (updated) => {
      queryClient.setQueryData(queryKeys.models.config, updated);
    },
  });
}

export function useTestModelConnectionMutation() {
  return useMutation({
    mutationFn: (payload: TestModelConnectionPayload) =>
      testModelConnection(payload),
  });
}
