import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  captureWindowAxSnapshot,
  checkBackendHealth,
  deleteWindowSnapshot,
  getDiagnosticsStatus,
  getEngineStatus,
  interruptControlLock,
  listObservableWindows,
  openLogsFolder,
  restartBackend,
  setDiagnosticLogging,
  type CaptureWindowSnapshotRequest,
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

export function useObservableWindowsQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.observableWindows,
    queryFn: listObservableWindows,
    enabled,
    staleTime: 5_000,
  });
}

export function useCaptureWindowSnapshotMutation() {
  return useMutation({
    mutationFn: (request: CaptureWindowSnapshotRequest = {}) =>
      captureWindowAxSnapshot(request),
  });
}

export function useDeleteWindowSnapshotMutation() {
  return useMutation({
    mutationFn: (snapshotId: string) => deleteWindowSnapshot(snapshotId),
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

export function useDiagnosticsStatusQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.diagnostics,
    queryFn: getDiagnosticsStatus,
    enabled,
    staleTime: 30_000,
  });
}

export function useSetDiagnosticLoggingMutation() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (enabled: boolean) => setDiagnosticLogging(enabled),
    onSuccess: (status) => {
      queryClient.setQueryData(queryKeys.diagnostics, status);
    },
  });
}

export function useOpenLogsFolderMutation() {
  return useMutation({
    mutationFn: () => openLogsFolder(),
  });
}
