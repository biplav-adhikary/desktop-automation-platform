import type { ReactNode } from "react";
import type {
  BackendLifecycleState,
  ControlLockStatusDto,
} from "@/api/backendClient";
import { ControlLockBanner } from "./ControlLockBanner";
import { type AppNavView, Sidebar } from "./Sidebar";

export interface AppShellProps {
  activeView: AppNavView;
  sidebarCollapsed: boolean;
  pendingApprovalCount: number;
  runningCount: number;
  backendState: BackendLifecycleState | null;
  capabilityCount: number;
  controlLock: ControlLockStatusDto | null | undefined;
  controlLockBusy?: boolean;
  platform?: string | null;
  onSelectView: (view: Exclude<AppNavView, "config">) => void;
  onToggleSidebar: () => void;
  onOpenCommandPalette: () => void;
  onInterruptControlLock: () => void;
  children: ReactNode;
}

export function AppShell({
  activeView,
  sidebarCollapsed,
  pendingApprovalCount,
  runningCount,
  backendState,
  capabilityCount,
  controlLock,
  controlLockBusy = false,
  platform,
  onSelectView,
  onToggleSidebar,
  onOpenCommandPalette,
  onInterruptControlLock,
  children,
}: AppShellProps) {
  return (
    <div className="flex h-screen overflow-hidden overscroll-none bg-[var(--bg-app)] text-[var(--text-primary)]">
      <Sidebar
        activeView={activeView}
        collapsed={sidebarCollapsed}
        pendingApprovalCount={pendingApprovalCount}
        runningCount={runningCount}
        backendState={backendState}
        capabilityCount={capabilityCount}
        platform={platform}
        onSelectView={onSelectView}
        onToggleCollapse={onToggleSidebar}
        onOpenCommandPalette={onOpenCommandPalette}
      />

      <div className="flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden">
        <ControlLockBanner
          controlLock={controlLock}
          disabled={controlLockBusy}
          onInterrupt={onInterruptControlLock}
        />
        <main className="min-h-0 min-w-0 flex-1 overflow-x-hidden overflow-y-auto overscroll-contain">
          {children}
        </main>
      </div>
    </div>
  );
}
