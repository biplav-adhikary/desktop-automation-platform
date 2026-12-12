import {
  Activity,
  ChevronRight,
  LayoutGrid,
  PanelLeft,
  Search,
  Settings,
  ShieldCheck,
  Zap,
} from "lucide-react";
import type { BackendLifecycleState } from "@/api/backendClient";
import {
  Tooltip,
  TooltipContent,
  TooltipTrigger,
} from "@/components/ui/tooltip";
import { cn } from "@/lib/cn";
import { getPlatformInfo } from "@/lib/platform";

export type AppNavView = "home" | "config" | "activity" | "system" | "settings";

export interface SidebarProps {
  activeView: AppNavView;
  collapsed: boolean;
  pendingApprovalCount: number;
  runningCount: number;
  backendState: BackendLifecycleState | null;
  capabilityCount: number;
  platform?: string | null;
  onSelectView: (view: Exclude<AppNavView, "config">) => void;
  onToggleCollapse: () => void;
  onOpenCommandPalette: () => void;
}

const NAV_ITEMS: Array<{
  id: Exclude<AppNavView, "config">;
  label: string;
  icon: typeof LayoutGrid;
}> = [
  { id: "home", label: "Workflows", icon: LayoutGrid },
  { id: "activity", label: "Activity", icon: Activity },
  { id: "system", label: "System", icon: ShieldCheck },
  { id: "settings", label: "Settings", icon: Settings },
];

export function Sidebar({
  activeView,
  collapsed,
  pendingApprovalCount,
  runningCount,
  backendState,
  capabilityCount,
  platform,
  onSelectView,
  onToggleCollapse,
  onOpenCommandPalette,
}: SidebarProps) {
  const platformInfo = getPlatformInfo(platform);
  const commandShortcut = platformInfo.shortcutKey("K");
  const sidebarShortcut = platformInfo.shortcutKey("\\");

  const statusColor =
    backendState === "Healthy"
      ? "var(--status-success)"
      : backendState === "Starting" || backendState === null
        ? "var(--status-warning)"
        : "var(--status-danger)";

  const statusText =
    backendState === "Healthy"
      ? capabilityCount > 0
        ? `Healthy · ${capabilityCount} tools`
        : "Healthy"
      : (backendState ?? "Preview");

  return (
    <aside
      aria-label="Primary navigation"
      className={cn(
        "flex h-full shrink-0 flex-col justify-between gap-4 overflow-y-auto overscroll-contain border-r border-[var(--border-subtle)] bg-[var(--bg-sidebar)] p-3 transition-[width] duration-200 ease-out",
        collapsed ? "w-[64px]" : "w-[232px]",
      )}
    >
      <div className="space-y-4">
        {/* Brand + Collapse button */}
        <div
          className={cn(
            "flex items-center px-1 pt-0.5",
            collapsed ? "justify-center" : "justify-between",
          )}
        >
          {!collapsed && (
            <div className="flex items-center gap-2.5 overflow-hidden">
              <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-gradient-to-br from-indigo-500 to-indigo-600 text-white shadow-[var(--shadow-primary)]">
                <Zap className="h-3.5 w-3.5" />
              </div>
              <span className="truncate text-sm font-semibold tracking-tight text-[var(--text-primary)]">
                Automate
              </span>
            </div>
          )}

          <Tooltip>
            <TooltipTrigger asChild>
              <button
                type="button"
                aria-label={collapsed ? "Expand sidebar" : "Collapse sidebar"}
                onClick={onToggleCollapse}
                className="flex h-7 w-7 items-center justify-center rounded-md text-[var(--text-muted)] transition-colors hover:bg-[var(--bg-surface-hover)] hover:text-[var(--text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer"
              >
                <PanelLeft className="h-4 w-4" />
              </button>
            </TooltipTrigger>
            <TooltipContent side="right">
              {collapsed
                ? `Expand sidebar (${sidebarShortcut})`
                : `Collapse sidebar (${sidebarShortcut})`}
            </TooltipContent>
          </Tooltip>
        </div>

        {/* Command Palette Trigger */}
        <Tooltip>
          <TooltipTrigger asChild>
            <button
              type="button"
              onClick={onOpenCommandPalette}
              aria-label="Open command palette"
              className={cn(
                "flex w-full items-center rounded-lg border border-[var(--border-default)] bg-[var(--bg-surface)] text-xs text-[var(--text-secondary)] shadow-[var(--shadow-control)] transition-colors hover:border-[var(--border-strong)] hover:bg-[var(--bg-elevated)] hover:text-[var(--text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
                collapsed
                  ? "justify-center p-2"
                  : "justify-between px-2.5 py-2",
              )}
            >
              <span className="flex items-center gap-2">
                <Search className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
                {!collapsed && <span>Quick jump…</span>}
              </span>
              {!collapsed && (
                <kbd className="rounded border border-[var(--border-default)] bg-[var(--bg-canvas)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--text-secondary)]">
                  {commandShortcut}
                </kbd>
              )}
            </button>
          </TooltipTrigger>
          {collapsed && (
            <TooltipContent side="right">
              Quick jump ({commandShortcut})
            </TooltipContent>
          )}
        </Tooltip>

        {/* Primary Nav Links */}
        <nav className="space-y-1">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            const isActive =
              activeView === item.id ||
              (activeView === "config" && item.id === "home");

            const button = (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelectView(item.id)}
                aria-current={isActive ? "page" : undefined}
                className={cn(
                  "flex w-full items-center rounded-lg border text-xs font-medium transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]",
                  collapsed
                    ? "relative justify-center p-2.5"
                    : "justify-between px-2.5 py-2",
                  isActive
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--text-primary)]"
                    : "border-transparent text-[var(--text-secondary)] hover:bg-[var(--bg-surface-hover)] hover:text-[var(--text-primary)]",
                )}
              >
                <span className="flex items-center gap-2.5">
                  <Icon
                    className={cn(
                      "h-4 w-4 shrink-0",
                      isActive && "text-[var(--accent-primary-hover)]",
                    )}
                    strokeWidth={1.6}
                  />
                  {!collapsed && <span>{item.label}</span>}
                </span>

                {item.id === "activity" && pendingApprovalCount > 0 && (
                  <span
                    className={cn(
                      "tabular-nums rounded-full border border-[var(--status-warning-border)] bg-[var(--status-warning-soft)] font-semibold text-[var(--status-warning)]",
                      collapsed
                        ? "absolute right-1.5 top-1.5 h-2 w-2 border-0 bg-[var(--status-warning)] p-0"
                        : "px-1.5 py-0.5 text-[11px]",
                    )}
                  >
                    {!collapsed ? pendingApprovalCount : null}
                  </span>
                )}

                {item.id === "activity" &&
                  pendingApprovalCount === 0 &&
                  runningCount > 0 && (
                    <span
                      className={cn(
                        "h-2 w-2 rounded-full bg-[var(--status-info)] animate-pulse",
                        collapsed && "absolute right-1.5 top-1.5",
                      )}
                    />
                  )}
              </button>
            );

            if (!collapsed) return button;

            return (
              <Tooltip key={item.id}>
                <TooltipTrigger asChild>{button}</TooltipTrigger>
                <TooltipContent side="right">{item.label}</TooltipContent>
              </Tooltip>
            );
          })}
        </nav>
      </div>

      {/* Compact Local Engine Health Pill */}
      <Tooltip>
        <TooltipTrigger asChild>
          <button
            type="button"
            onClick={() => onSelectView("system")}
            aria-label={`Local Engine: ${statusText}`}
            className={cn(
              "flex w-full shrink-0 items-center rounded-xl border border-[var(--border-default)] bg-[var(--bg-surface)] text-left shadow-[var(--shadow-control)] transition-colors hover:border-[var(--border-strong)] hover:bg-[var(--bg-elevated)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
              collapsed
                ? "justify-center p-2.5"
                : "justify-between gap-2 p-2.5",
            )}
          >
            <div className="flex min-w-0 items-center gap-2.5">
              <span className="relative flex h-2.5 w-2.5 shrink-0">
                <span
                  className="relative inline-flex h-2.5 w-2.5 rounded-full"
                  style={{ backgroundColor: statusColor }}
                />
              </span>
              {!collapsed && (
                <div className="min-w-0">
                  <div className="truncate text-xs font-medium text-[var(--text-primary)]">
                    Local Engine
                  </div>
                  <div className="truncate text-[11px] text-[var(--text-muted)]">
                    {statusText}
                  </div>
                </div>
              )}
            </div>
            {!collapsed && (
              <ChevronRight className="h-3.5 w-3.5 shrink-0 text-[var(--text-muted)]" />
            )}
          </button>
        </TooltipTrigger>
        {collapsed && (
          <TooltipContent side="right">
            Local Engine · {statusText}
          </TooltipContent>
        )}
      </Tooltip>
    </aside>
  );
}
