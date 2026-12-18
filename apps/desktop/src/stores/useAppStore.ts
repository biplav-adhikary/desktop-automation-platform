import { create } from "zustand";
import {
  createJSONStorage,
  persist,
  type StateStorage,
} from "zustand/middleware";
import type { BackendStatusSnapshot } from "@/api/backendClient";
import type { AppNavView } from "@/components/layout/Sidebar";
import type { ResolvedTheme, ThemePreference } from "@/hooks/useTheme";

export type ModeFilter = "ALL" | "DETERMINISTIC" | "AI_POWERED";

const memoryFallback = new Map<string, string>();

const safeLocalStorage: StateStorage = {
  getItem: (name) => {
    try {
      if (
        typeof window !== "undefined" &&
        window.localStorage &&
        typeof window.localStorage.getItem === "function"
      ) {
        return window.localStorage.getItem(name);
      }
    } catch {
      // Fallback to in-memory store.
    }
    return memoryFallback.get(name) ?? null;
  },
  setItem: (name, value) => {
    try {
      if (
        typeof window !== "undefined" &&
        window.localStorage &&
        typeof window.localStorage.setItem === "function"
      ) {
        window.localStorage.setItem(name, value);
        return;
      }
    } catch {
      // Fallback to in-memory store.
    }
    memoryFallback.set(name, value);
  },
  removeItem: (name) => {
    try {
      if (
        typeof window !== "undefined" &&
        window.localStorage &&
        typeof window.localStorage.removeItem === "function"
      ) {
        window.localStorage.removeItem(name);
        return;
      }
    } catch {
      // Fallback to in-memory store.
    }
    memoryFallback.delete(name);
  },
};

export interface AppStoreState {
  // Persisted preferences
  theme: ThemePreference;
  sidebarCollapsed: boolean;
  onboardingCompleted: boolean;
  onboardingDismissedAt: string | null;
  snapDelaySeconds: number;
  snapFeedbackEnabled: boolean;

  // Ephemeral UI / chrome state
  activeView: AppNavView;
  selectedWorkflowId: string | null;
  workflowPrefillInputs: Record<string, unknown> | null;
  selectedExecutionId: string | null;
  modeFilter: ModeFilter;
  categoryFilter: string;
  commandPaletteOpen: boolean;
  backendStatus: BackendStatusSnapshot | null;
  backendIpcError: string | null;

  // Actions
  setTheme: (theme: ThemePreference) => void;
  toggleTheme: (resolvedTheme: ResolvedTheme) => void;
  setSidebarCollapsed: (collapsed: boolean) => void;
  toggleSidebar: () => void;
  completeOnboarding: () => void;
  replayOnboarding: () => void;
  setSnapDelaySeconds: (seconds: number) => void;
  setSnapFeedbackEnabled: (enabled: boolean) => void;
  setActiveView: (view: AppNavView) => void;
  openWorkflowConfig: (
    workflowId: string,
    prefillInputs?: Record<string, unknown> | null,
  ) => void;
  clearWorkflowPrefillInputs: () => void;
  openExecution: (executionId: string) => void;
  setSelectedExecutionId: (executionId: string | null) => void;
  setModeFilter: (filter: ModeFilter) => void;
  setCategoryFilter: (category: string) => void;
  resetFilters: () => void;
  setCommandPaletteOpen: (open: boolean) => void;
  setBackendStatus: (snapshot: BackendStatusSnapshot | null) => void;
  setBackendIpcError: (error: string | null) => void;
}

export const INITIAL_APP_STORE_STATE = {
  theme: "dark" as ThemePreference,
  sidebarCollapsed: false,
  onboardingCompleted: false,
  onboardingDismissedAt: null as string | null,
  snapDelaySeconds: 3,
  snapFeedbackEnabled: true,
  activeView: "home" as AppNavView,
  selectedWorkflowId: null as string | null,
  workflowPrefillInputs: null as Record<string, unknown> | null,
  selectedExecutionId: null as string | null,
  modeFilter: "ALL" as ModeFilter,
  categoryFilter: "ALL",
  commandPaletteOpen: false,
  backendStatus: null as BackendStatusSnapshot | null,
  backendIpcError: null as string | null,
};

export const useAppStore = create<AppStoreState>()(
  persist(
    (set) => ({
      ...INITIAL_APP_STORE_STATE,

      setTheme: (theme) => set({ theme }),
      toggleTheme: (resolvedTheme) =>
        set({ theme: resolvedTheme === "dark" ? "light" : "dark" }),

      setSidebarCollapsed: (sidebarCollapsed) => set({ sidebarCollapsed }),
      toggleSidebar: () =>
        set((state) => ({ sidebarCollapsed: !state.sidebarCollapsed })),

      completeOnboarding: () =>
        set({
          onboardingCompleted: true,
          onboardingDismissedAt: new Date().toISOString(),
        }),
      replayOnboarding: () =>
        set({
          onboardingCompleted: false,
          commandPaletteOpen: false,
        }),
      setSnapDelaySeconds: (seconds) =>
        set({
          snapDelaySeconds: Math.max(2, Math.min(15, Math.round(seconds))),
        }),
      setSnapFeedbackEnabled: (snapFeedbackEnabled) =>
        set({ snapFeedbackEnabled }),

      setActiveView: (activeView) => set({ activeView }),
      openWorkflowConfig: (workflowId, prefillInputs = null) =>
        set({
          selectedWorkflowId: workflowId,
          workflowPrefillInputs: prefillInputs,
          activeView: "config",
        }),
      clearWorkflowPrefillInputs: () => set({ workflowPrefillInputs: null }),
      openExecution: (executionId) =>
        set({ selectedExecutionId: executionId, activeView: "activity" }),
      setSelectedExecutionId: (selectedExecutionId) =>
        set({ selectedExecutionId }),

      setModeFilter: (modeFilter) => set({ modeFilter }),
      setCategoryFilter: (categoryFilter) => set({ categoryFilter }),
      resetFilters: () => set({ modeFilter: "ALL", categoryFilter: "ALL" }),

      setCommandPaletteOpen: (commandPaletteOpen) =>
        set({ commandPaletteOpen }),
      setBackendStatus: (backendStatus) => set({ backendStatus }),
      setBackendIpcError: (backendIpcError) => set({ backendIpcError }),
    }),
    {
      name: "dap.ui.store.v1",
      storage: createJSONStorage(() => safeLocalStorage),
      partialize: (state) => ({
        theme: state.theme,
        sidebarCollapsed: state.sidebarCollapsed,
        onboardingCompleted: state.onboardingCompleted,
        onboardingDismissedAt: state.onboardingDismissedAt,
        snapDelaySeconds: state.snapDelaySeconds,
        snapFeedbackEnabled: state.snapFeedbackEnabled,
      }),
    },
  ),
);
