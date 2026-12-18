import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  cancelExecution,
  decideApproval,
  getExecution,
  getExecutionEvents,
  getExecutionJournal,
  getSuggestedFolders,
  getWorkflow,
  listExecutions,
  listWorkflows,
  pauseExecution,
  refineExecutionPlan,
  refineExecutionReport,
  resumeExecution,
  startExecution,
  undoExecution,
  type ApprovalDecisionPayload,
  type ExecutionResponse,
  type ExecutionState,
  type StartExecutionPayload,
} from "@/api/workflowClient";
import { queryKeys } from "@/lib/queryClient";
import { useAppStore } from "@/stores/useAppStore";

export function isActiveExecutionState(
  state: ExecutionState | undefined,
): boolean {
  return (
    state === "QUEUED" ||
    state === "VALIDATING" ||
    state === "RUNNING" ||
    state === "COMPENSATING"
  );
}

export function useWorkflowsQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.workflows.all,
    queryFn: listWorkflows,
    enabled,
    staleTime: 30_000,
  });
}

export function useWorkflowDetailQuery(
  workflowId: string | null,
  enabled: boolean,
) {
  return useQuery({
    queryKey: queryKeys.workflows.detail(workflowId ?? ""),
    queryFn: () => getWorkflow(workflowId!),
    enabled: enabled && Boolean(workflowId),
    staleTime: 60_000,
  });
}

export function useSuggestedFoldersQuery(enabled: boolean) {
  return useQuery({
    queryKey: queryKeys.suggestedFolders,
    queryFn: getSuggestedFolders,
    enabled,
    staleTime: 300_000,
  });
}

export function useExecutionsQuery(enabled: boolean, limit = 20) {
  return useQuery({
    queryKey: queryKeys.executions.all,
    queryFn: () => listExecutions(limit),
    enabled,
    refetchInterval: (query) => {
      const list = query.state.data;
      if (!list) return false;
      return list.some((exec) => isActiveExecutionState(exec.state))
        ? 1500
        : false;
    },
  });
}

export function useExecutionDetailQuery(
  executionId: string | null,
  enabled: boolean,
) {
  const queryClient = useQueryClient();

  return useQuery({
    queryKey: queryKeys.executions.detail(executionId ?? ""),
    queryFn: async () => {
      const prevDetail = queryClient.getQueryData<ExecutionResponse>(
        queryKeys.executions.detail(executionId!),
      );
      const next = await getExecution(executionId!);
      // Keep the recent executions list synchronized whenever detail updates.
      queryClient.setQueryData<ExecutionResponse[]>(
        queryKeys.executions.all,
        (prev) => {
          if (!prev) return [next];
          const exists = prev.some((item) => item.id === next.id);
          return exists
            ? prev.map((item) => (item.id === next.id ? next : item))
            : [next, ...prev];
        },
      );
      // When an execution transitions state (e.g. RUNNING -> SUCCEEDED), fetch the final
      // timeline events and rollback journal immediately so the Undo banner never misses entries.
      if (
        prevDetail &&
        (prevDetail.state !== next.state ||
          prevDetail.updatedAt !== next.updatedAt)
      ) {
        void queryClient.invalidateQueries({
          queryKey: queryKeys.executions.events(next.id),
        });
        void queryClient.invalidateQueries({
          queryKey: queryKeys.executions.journal(next.id),
        });
      }
      return next;
    },
    enabled: enabled && Boolean(executionId),
    refetchInterval: (query) =>
      isActiveExecutionState(query.state.data?.state) ? 750 : false,
  });
}

export function useExecutionEventsQuery(
  executionId: string | null,
  executionState: ExecutionState | undefined,
  enabled: boolean,
) {
  return useQuery({
    queryKey: queryKeys.executions.events(executionId ?? ""),
    queryFn: () => getExecutionEvents(executionId!, 0),
    enabled: enabled && Boolean(executionId),
    refetchInterval: isActiveExecutionState(executionState) ? 750 : false,
  });
}

export function useExecutionJournalQuery(
  executionId: string | null,
  executionState: ExecutionState | undefined,
  enabled: boolean,
) {
  return useQuery({
    queryKey: queryKeys.executions.journal(executionId ?? ""),
    queryFn: () => getExecutionJournal(executionId!),
    enabled: enabled && Boolean(executionId),
    refetchInterval: isActiveExecutionState(executionState) ? 1500 : false,
  });
}

export function useStartExecutionMutation() {
  const queryClient = useQueryClient();
  const openExecution = useAppStore((s) => s.openExecution);

  return useMutation({
    mutationFn: (payload: StartExecutionPayload) =>
      startExecution(payload, true),
    onSuccess: (created) => {
      queryClient.setQueryData(
        queryKeys.executions.detail(created.id),
        created,
      );
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.all,
      });
      openExecution(created.id);
    },
  });
}

function useExecutionActionMutation<TArgs>(
  actionFn: (args: TArgs) => Promise<ExecutionResponse>,
) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: actionFn,
    onSuccess: (updated) => {
      queryClient.setQueryData(
        queryKeys.executions.detail(updated.id),
        updated,
      );
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.all,
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.events(updated.id),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.journal(updated.id),
      });
    },
  });
}

export function useDecideApprovalMutation() {
  return useExecutionActionMutation(
    ({
      executionId,
      approvalId,
      payload,
    }: {
      executionId: string;
      approvalId: string;
      payload: ApprovalDecisionPayload;
    }) => decideApproval(executionId, approvalId, payload, true),
  );
}

export function usePauseExecutionMutation() {
  return useExecutionActionMutation((executionId: string) =>
    pauseExecution(executionId),
  );
}

export function useResumeExecutionMutation() {
  return useExecutionActionMutation((executionId: string) =>
    resumeExecution(executionId),
  );
}

export function useCancelExecutionMutation() {
  return useExecutionActionMutation((executionId: string) =>
    cancelExecution(executionId),
  );
}

export function useUndoExecutionMutation() {
  return useExecutionActionMutation((executionId: string) =>
    undoExecution(executionId),
  );
}

export function useRefineExecutionPlanMutation() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({
      executionId,
      instruction,
    }: {
      executionId: string;
      instruction: string;
    }) => refineExecutionPlan(executionId, instruction),
    onSuccess: (refined) => {
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.detail(refined.executionId),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.all,
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.events(refined.executionId),
      });
    },
  });
}

export function useRefineExecutionReportMutation() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({
      executionId,
      instruction,
    }: {
      executionId: string;
      instruction: string;
    }) => refineExecutionReport(executionId, instruction),
    onSuccess: (_report, variables) => {
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.detail(variables.executionId),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.all,
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.executions.events(variables.executionId),
      });
    },
  });
}
