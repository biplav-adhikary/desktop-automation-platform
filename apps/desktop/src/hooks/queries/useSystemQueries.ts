import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  checkBackendHealth,
  getEngineStatus,
  interruptControlLock,
  restartBackend,
} from "@/api/backendClient";
import { queryKeys } from "@/lib/queryClient";
import { useAppStore } from "@/stores/useAppStore";

export function useEngineStatusQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.engineStatus,
    queryFn: getEngineStatus,
    enabled,
    staleTime: 15_000,
  });
}

export function useCheckHealthMutation() {
  const queryClient = useQueryClient();
  const setBackendStatus = useAppStore((s) => s.setBackendStatus);
  const setBackendIpcError = useAppStore((s) => s.setBackendIpcError);

  return useMutation({
    mutationFn: checkBackendHealth,
    onSuccess: (snapshot) => {
      setBackendStatus(snapshot);
      setBackendIpcError(null);
      if (snapshot.state === "Healthy") {
        void queryClient.invalidateQueries({
          queryKey: queryKeys.engineStatus,
        });
        void queryClient.invalidateQueries({
          queryKey: queryKeys.workflows.all,
        });
        void queryClient.invalidateQueries({
          queryKey: queryKeys.executions.all,
        });
      }
    },
    onError: (err) => {
      setBackendIpcError(err instanceof Error ? err.message : String(err));
    },
  });
}

export function useRestartBackendMutation() {
  const queryClient = useQueryClient();
  const setBackendStatus = useAppStore((s) => s.setBackendStatus);
  const setBackendIpcError = useAppStore((s) => s.setBackendIpcError);

  return useMutation({
    mutationFn: restartBackend,
    onSuccess: (snapshot) => {
      setBackendStatus(snapshot);
      setBackendIpcError(null);
      void queryClient.invalidateQueries({ queryKey: queryKeys.engineStatus });
      void queryClient.invalidateQueries({ queryKey: queryKeys.workflows.all });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.all,
      });
    },
    onError: (err) => {
      setBackendIpcError(err instanceof Error ? err.message : String(err));
    },
  });
}

export function useInterruptControlLockMutation() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: interruptControlLock,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: queryKeys.engineStatus });
    },
  });
}
