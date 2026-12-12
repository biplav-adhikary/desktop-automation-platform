import { useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import {
  getBackendStatus,
  isTauriRuntime,
  subscribeBackendStatus,
} from "@/api/backendClient";
import { AppShell } from "@/components/layout/AppShell";
import { CommandPalette } from "@/components/layout/CommandPalette";
import { ActivityView } from "@/features/execution/ActivityView";
import { FixtureSandboxView } from "@/features/fixture/FixtureSandboxView";
import { OnboardingFlow } from "@/features/onboarding/OnboardingFlow";
import { SettingsView } from "@/features/settings/SettingsView";
import { SystemReadinessView } from "@/features/system/SystemReadinessView";
import { WorkflowConfigView } from "@/features/workflows/WorkflowConfigView";
import { WorkflowHomeView } from "@/features/workflows/WorkflowHomeView";
import {
  useDeleteModelKeyMutation,
  useModelCatalogQuery,
  useModelConfigQuery,
  useSaveModelConfigMutation,
  useTestModelConnectionMutation,
} from "@/hooks/queries/useModelQueries";
import {
  useCheckHealthMutation,
  useEngineStatusQuery,
  useInterruptControlLockMutation,
  useRestartBackendMutation,
} from "@/hooks/queries/useSystemQueries";
import {
  isActiveExecutionState,
  useCancelExecutionMutation,
  useDecideApprovalMutation,
  useExecutionDetailQuery,
  useExecutionEventsQuery,
  useExecutionJournalQuery,
  useExecutionsQuery,
  usePauseExecutionMutation,
  useResumeExecutionMutation,
  useStartExecutionMutation,
  useSuggestedFoldersQuery,
  useUndoExecutionMutation,
  useWorkflowDetailQuery,
  useWorkflowsQuery,
} from "@/hooks/queries/useWorkflowQueries";
import { useKeyboardShortcuts } from "@/hooks/useKeyboardShortcuts";
import { useTheme } from "@/hooks/useTheme";
import { queryKeys } from "@/lib/queryClient";
import { useAppStore } from "@/stores/useAppStore";

export function App() {
  const tauriAvailable = isTauriRuntime();
  const isFixtureMode =
    typeof window !== "undefined" &&
    new URLSearchParams(window.location.search).get("fixture") === "1";

  const queryClient = useQueryClient();
  const { theme, resolvedTheme, setTheme, toggleTheme } = useTheme();

  // Global UI & app chrome state (Zustand + persist)
  const onboardingCompleted = useAppStore((s) => s.onboardingCompleted);
  const completeOnboarding = useAppStore((s) => s.completeOnboarding);
  const replayOnboarding = useAppStore((s) => s.replayOnboarding);
  const sidebarCollapsed = useAppStore((s) => s.sidebarCollapsed);
  const toggleSidebar = useAppStore((s) => s.toggleSidebar);
  const activeView = useAppStore((s) => s.activeView);
  const setActiveView = useAppStore((s) => s.setActiveView);
  const selectedWorkflowId = useAppStore((s) => s.selectedWorkflowId);
  const openWorkflowConfig = useAppStore((s) => s.openWorkflowConfig);
  const selectedExecutionId = useAppStore((s) => s.selectedExecutionId);
  const openExecution = useAppStore((s) => s.openExecution);
  const setSelectedExecutionId = useAppStore((s) => s.setSelectedExecutionId);
  const commandPaletteOpen = useAppStore((s) => s.commandPaletteOpen);
  const setCommandPaletteOpen = useAppStore((s) => s.setCommandPaletteOpen);
  const backendStatus = useAppStore((s) => s.backendStatus);
  const setBackendStatus = useAppStore((s) => s.setBackendStatus);
  const backendIpcError = useAppStore((s) => s.backendIpcError);
  const setBackendIpcError = useAppStore((s) => s.setBackendIpcError);

  useKeyboardShortcuts({
    onOpenCommandPalette: () => {
      if (onboardingCompleted && !isFixtureMode) {
        setCommandPaletteOpen(!useAppStore.getState().commandPaletteOpen);
      }
    },
    onToggleSidebar: () => {
      if (onboardingCompleted && !isFixtureMode) {
        toggleSidebar();
      }
    },
  });

  // Subscribe to Tauri managed-backend lifecycle events and push into Zustand store
  useEffect(() => {
    if (!tauriAvailable || isFixtureMode) return;

    let active = true;
    let unlisten: (() => void) | undefined;

    const handleSnapshot = (
      snapshot: Awaited<ReturnType<typeof getBackendStatus>>,
    ) => {
      if (!active) return;
      const prevHealthy =
        useAppStore.getState().backendStatus?.state === "Healthy";
      setBackendStatus(snapshot);
      setBackendIpcError(null);
      if (!prevHealthy && snapshot.state === "Healthy") {
        void queryClient.invalidateQueries({
          queryKey: queryKeys.engineStatus,
        });
        void queryClient.invalidateQueries({
          queryKey: queryKeys.workflows.all,
        });
        void queryClient.invalidateQueries({
          queryKey: queryKeys.executions.all,
        });
        void queryClient.invalidateQueries({
          queryKey: queryKeys.models.all,
        });
      }
    };

    getBackendStatus()
      .then(handleSnapshot)
      .catch((err) => {
        if (!active) return;
        setBackendIpcError(err instanceof Error ? err.message : String(err));
      });

    subscribeBackendStatus(handleSnapshot)
      .then((fn) => {
        if (active) unlisten = fn;
        else fn();
      })
      .catch((err) => {
        if (!active) return;
        setBackendIpcError(err instanceof Error ? err.message : String(err));
      });

    return () => {
      active = false;
      unlisten?.();
    };
  }, [
    tauriAvailable,
    isFixtureMode,
    queryClient,
    setBackendStatus,
    setBackendIpcError,
  ]);

  const backendHealthy = tauriAvailable && backendStatus?.state === "Healthy";

  // Server/IPC queries via TanStack Query
  const engineStatusQuery = useEngineStatusQuery(
    backendHealthy && !isFixtureMode,
  );
  const modelCatalogQuery = useModelCatalogQuery(
    backendHealthy && !isFixtureMode,
  );
  const modelConfigQuery = useModelConfigQuery(
    backendHealthy && !isFixtureMode,
  );
  const workflowsQuery = useWorkflowsQuery(backendHealthy && !isFixtureMode);
  const suggestedFoldersQuery = useSuggestedFoldersQuery(
    backendHealthy && !isFixtureMode,
  );
  const executionsQuery = useExecutionsQuery(backendHealthy && !isFixtureMode);
  const selectedWorkflowQuery = useWorkflowDetailQuery(
    selectedWorkflowId,
    backendHealthy && !isFixtureMode && activeView === "config",
  );

  const executions = executionsQuery.data ?? [];
  const effectiveExecutionId = selectedExecutionId ?? executions[0]?.id ?? null;

  const executionDetailQuery = useExecutionDetailQuery(
    effectiveExecutionId,
    backendHealthy && !isFixtureMode && activeView === "activity",
  );

  const activeExecution =
    executionDetailQuery.data ??
    executions.find((item) => item.id === effectiveExecutionId) ??
    null;

  const eventsQuery = useExecutionEventsQuery(
    activeExecution?.id ?? null,
    activeExecution?.state,
    backendHealthy && !isFixtureMode && activeView === "activity",
  );

  const journalQuery = useExecutionJournalQuery(
    activeExecution?.id ?? null,
    activeExecution?.state,
    backendHealthy && !isFixtureMode && activeView === "activity",
  );

  // Mutations with automatic TanStack Query cache invalidation
  const checkHealthMutation = useCheckHealthMutation();
  const restartBackendMutation = useRestartBackendMutation();
  const interruptLockMutation = useInterruptControlLockMutation();
  const startExecutionMutation = useStartExecutionMutation();
  const decideApprovalMutation = useDecideApprovalMutation();
  const pauseMutation = usePauseExecutionMutation();
  const resumeMutation = useResumeExecutionMutation();
  const cancelMutation = useCancelExecutionMutation();
  const undoMutation = useUndoExecutionMutation();
  const saveModelConfigMutation = useSaveModelConfigMutation();
  const deleteModelKeyMutation = useDeleteModelKeyMutation();
  const testModelConnectionMutation = useTestModelConnectionMutation();

  if (isFixtureMode) {
    return (
      <div className="h-screen overflow-y-auto overscroll-contain bg-[var(--bg-app)] p-6 text-[var(--text-primary)]">
        <div className="mx-auto max-w-2xl">
          <FixtureSandboxView />
        </div>
      </div>
    );
  }

  if (!onboardingCompleted) {
    return (
      <OnboardingFlow
        backendStatus={backendStatus}
        engineStatus={engineStatusQuery.data ?? null}
        tauriAvailable={tauriAvailable}
        onRefreshHealth={() => checkHealthMutation.mutate()}
        onComplete={completeOnboarding}
      />
    );
  }

  const workflows = workflowsQuery.data ?? [];
  const pendingApprovalCount = executions.filter(
    (item) => item.state === "AWAITING_APPROVAL",
  ).length;
  const runningCount = executions.filter((item) =>
    isActiveExecutionState(item.state),
  ).length;

  const executionActionPending =
    decideApprovalMutation.isPending ||
    pauseMutation.isPending ||
    resumeMutation.isPending ||
    cancelMutation.isPending ||
    undoMutation.isPending;

  const executionActionError =
    decideApprovalMutation.error?.message ??
    pauseMutation.error?.message ??
    resumeMutation.error?.message ??
    cancelMutation.error?.message ??
    undoMutation.error?.message ??
    null;

  return (
    <>
      <AppShell
        activeView={activeView}
        sidebarCollapsed={sidebarCollapsed}
        pendingApprovalCount={pendingApprovalCount}
        runningCount={runningCount}
        backendState={backendStatus?.state ?? null}
        capabilityCount={engineStatusQuery.data?.capabilities.length ?? 0}
        controlLock={engineStatusQuery.data?.controlLock}
        controlLockBusy={interruptLockMutation.isPending}
        onSelectView={(view) => setActiveView(view)}
        onToggleSidebar={toggleSidebar}
        onOpenCommandPalette={() => setCommandPaletteOpen(true)}
        onInterruptControlLock={() => interruptLockMutation.mutate()}
      >
        {activeView === "home" && (
          <WorkflowHomeView
            workflows={workflows}
            loading={workflowsQuery.isLoading}
            error={
              workflowsQuery.error instanceof Error
                ? workflowsQuery.error.message
                : null
            }
            executions={executions}
            onRefresh={() => {
              void workflowsQuery.refetch();
              void executionsQuery.refetch();
            }}
          />
        )}

        {activeView === "config" && (
          <WorkflowConfigView
            workflow={selectedWorkflowQuery.data ?? null}
            loading={selectedWorkflowQuery.isLoading}
            error={
              selectedWorkflowQuery.error instanceof Error
                ? selectedWorkflowQuery.error.message
                : null
            }
            suggestedFolders={suggestedFoldersQuery.data ?? []}
            activeModel={modelConfigQuery.data?.active ?? null}
            platformHint={engineStatusQuery.data?.permissions.platform}
            submitting={startExecutionMutation.isPending}
            submitError={
              startExecutionMutation.error instanceof Error
                ? startExecutionMutation.error.message
                : null
            }
            onBack={() => setActiveView("home")}
            onOpenSettings={() => setActiveView("settings")}
            onSubmit={(payload) => startExecutionMutation.mutate(payload)}
          />
        )}

        {activeView === "activity" && (
          <ActivityView
            workflows={workflows}
            executions={executions}
            activeExecution={activeExecution}
            events={eventsQuery.data ?? []}
            journal={journalQuery.data ?? []}
            platformHint={engineStatusQuery.data?.permissions.platform}
            actionPending={executionActionPending}
            actionError={executionActionError}
            onSelectExecution={(id) => setSelectedExecutionId(id)}
            onDecideApproval={(executionId, approvalId, payload) =>
              decideApprovalMutation.mutate({
                executionId,
                approvalId,
                payload,
              })
            }
            onPause={(id) => pauseMutation.mutate(id)}
            onResume={(id) => resumeMutation.mutate(id)}
            onCancel={(id) => cancelMutation.mutate(id)}
            onUndo={(id) => undoMutation.mutate(id)}
            onGoToWorkflows={() => setActiveView("home")}
          />
        )}

        {activeView === "system" && (
          <SystemReadinessView
            backendStatus={backendStatus}
            engineStatus={engineStatusQuery.data ?? null}
            tauriAvailable={tauriAvailable}
            actionPending={
              checkHealthMutation.isPending || restartBackendMutation.isPending
            }
            backendError={backendIpcError}
            engineError={
              engineStatusQuery.error instanceof Error
                ? engineStatusQuery.error.message
                : null
            }
            onCheckHealth={() => checkHealthMutation.mutate()}
            onRestartBackend={() => restartBackendMutation.mutate()}
            onRefreshEngine={() => void engineStatusQuery.refetch()}
          />
        )}

        {activeView === "settings" && (
          <SettingsView
            theme={theme}
            platformHint={engineStatusQuery.data?.permissions.platform}
            modelCatalog={modelCatalogQuery.data ?? []}
            modelConfig={modelConfigQuery.data ?? null}
            modelLoading={
              modelCatalogQuery.isLoading || modelConfigQuery.isLoading
            }
            modelSaving={saveModelConfigMutation.isPending}
            modelDeletingKey={deleteModelKeyMutation.isPending}
            modelTesting={testModelConnectionMutation.isPending}
            modelSaveError={
              saveModelConfigMutation.error instanceof Error
                ? saveModelConfigMutation.error.message
                : deleteModelKeyMutation.error instanceof Error
                  ? deleteModelKeyMutation.error.message
                  : null
            }
            modelTestResult={testModelConnectionMutation.data ?? null}
            modelTestError={
              testModelConnectionMutation.error instanceof Error
                ? testModelConnectionMutation.error.message
                : null
            }
            onChangeTheme={setTheme}
            onReplayOnboarding={replayOnboarding}
            onSaveModelConfig={(payload, onSuccess) =>
              saveModelConfigMutation.mutate(payload, {
                onSuccess: () => onSuccess?.(),
              })
            }
            onDeleteModelKey={(providerId) =>
              deleteModelKeyMutation.mutate(providerId)
            }
            onTestModelConnection={(payload) =>
              testModelConnectionMutation.mutate(payload)
            }
          />
        )}
      </AppShell>

      <CommandPalette
        open={commandPaletteOpen}
        onOpenChange={setCommandPaletteOpen}
        workflows={workflows}
        executions={executions}
        resolvedTheme={resolvedTheme}
        onSelectWorkflow={openWorkflowConfig}
        onSelectExecution={openExecution}
        onNavigate={(view) => setActiveView(view)}
        onToggleTheme={toggleTheme}
        onToggleSidebar={toggleSidebar}
        onCheckHealth={() => checkHealthMutation.mutate()}
        onReplayOnboarding={replayOnboarding}
      />
    </>
  );
}

export default App;
