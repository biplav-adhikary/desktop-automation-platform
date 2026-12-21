import {
  Activity,
  FolderOpen,
  LayoutGrid,
  Moon,
  PanelLeft,
  RefreshCw,
  RotateCcw,
  Settings,
  ShieldCheck,
  Sparkles,
  Sun,
} from "lucide-react";
import type { ExecutionResponse, WorkflowSummary } from "@/api/workflowClient";
import type { ResolvedTheme } from "@/hooks/useTheme";
import {
  Command,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
} from "@/components/ui/command";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogTitle,
} from "@/components/ui/dialog";
import { formatExecutionMode, formatExecutionState } from "@/lib/format";
import { getPlatformInfo } from "@/lib/platform";
import type { AppNavView } from "./Sidebar";

export interface CommandPaletteProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  workflows: WorkflowSummary[];
  executions: ExecutionResponse[];
  resolvedTheme: ResolvedTheme;
  onSelectWorkflow: (workflowId: string) => void;
  onSelectExecution: (executionId: string) => void;
  onNavigate: (view: Exclude<AppNavView, "config">) => void;
  onToggleTheme: () => void;
  onToggleSidebar: () => void;
  onCheckHealth: () => void;
  onOpenLogsFolder?: () => void;
  onReplayOnboarding: () => void;
}

export function CommandPalette({
  open,
  onOpenChange,
  workflows,
  executions,
  resolvedTheme,
  onSelectWorkflow,
  onSelectExecution,
  onNavigate,
  onToggleTheme,
  onToggleSidebar,
  onCheckHealth,
  onOpenLogsFolder,
  onReplayOnboarding,
}: CommandPaletteProps) {
  const platform = getPlatformInfo();

  const runAndClose = (fn: () => void) => {
    onOpenChange(false);
    fn();
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="top-[12%] max-h-[80vh] translate-y-0 overflow-hidden p-0 sm:top-[20%]">
        <DialogTitle className="sr-only">Command Palette</DialogTitle>
        <DialogDescription className="sr-only">
          Search workflows, recent runs, navigation, and quick actions.
        </DialogDescription>
        <Command>
          <CommandInput placeholder="Search workflows, runs, or actions…" />
          <CommandList>
            <CommandEmpty>No matching workflows or commands.</CommandEmpty>

            {workflows.length > 0 && (
              <CommandGroup heading="Workflows">
                {workflows.map((wf) => (
                  <CommandItem
                    key={wf.id}
                    value={`${wf.name} ${wf.description} ${wf.category} ${formatExecutionMode(wf.executionMode)}`}
                    onSelect={() => runAndClose(() => onSelectWorkflow(wf.id))}
                  >
                    <span className="truncate font-medium">{wf.name}</span>
                    <span className="shrink-0 text-[11px] text-[var(--text-muted)]">
                      {formatExecutionMode(wf.executionMode)}
                    </span>
                  </CommandItem>
                ))}
              </CommandGroup>
            )}

            {executions.length > 0 && (
              <CommandGroup heading="Recent Runs">
                {executions.slice(0, 5).map((exec) => (
                  <CommandItem
                    key={exec.id}
                    value={`${exec.workflowId} ${exec.state} ${exec.id}`}
                    onSelect={() =>
                      runAndClose(() => onSelectExecution(exec.id))
                    }
                  >
                    <span className="truncate">
                      {exec.workflowId}{" "}
                      <span className="font-mono text-[11px] text-[var(--text-muted)]">
                        #{exec.id.slice(0, 8)}
                      </span>
                    </span>
                    <span className="shrink-0 text-[11px] text-[var(--text-muted)]">
                      {formatExecutionState(exec.state)}
                    </span>
                  </CommandItem>
                ))}
              </CommandGroup>
            )}

            <CommandGroup heading="Navigation">
              <CommandItem
                value="Go to Home Workflows"
                onSelect={() => runAndClose(() => onNavigate("home"))}
              >
                <span className="flex items-center gap-2">
                  <LayoutGrid className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  Go to Workflows
                </span>
              </CommandItem>
              <CommandItem
                value="Go to Activity Runs Approvals"
                onSelect={() => runAndClose(() => onNavigate("activity"))}
              >
                <span className="flex items-center gap-2">
                  <Activity className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  Go to Activity &amp; Approvals
                </span>
              </CommandItem>
              <CommandItem
                value="Go to System Permissions Health"
                onSelect={() => runAndClose(() => onNavigate("system"))}
              >
                <span className="flex items-center gap-2">
                  <ShieldCheck className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  Go to System &amp; Permissions
                </span>
              </CommandItem>
              <CommandItem
                value="Go to Settings Appearance"
                onSelect={() => runAndClose(() => onNavigate("settings"))}
              >
                <span className="flex items-center gap-2">
                  <Settings className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  Go to Settings
                </span>
              </CommandItem>
            </CommandGroup>

            <CommandGroup heading="Quick Actions">
              <CommandItem
                value="Toggle Dark Light Theme Appearance"
                onSelect={() => runAndClose(onToggleTheme)}
              >
                <span className="flex items-center gap-2">
                  {resolvedTheme === "dark" ? (
                    <Sun className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  ) : (
                    <Moon className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  )}
                  Switch to {resolvedTheme === "dark" ? "Light" : "Dark"} Theme
                </span>
              </CommandItem>
              <CommandItem
                value="Toggle Sidebar"
                onSelect={() => runAndClose(onToggleSidebar)}
              >
                <span className="flex items-center gap-2">
                  <PanelLeft className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  Toggle Sidebar
                </span>
                <kbd className="font-mono text-[11px] text-[var(--text-muted)]">
                  {platform.shortcutKey("\\")}
                </kbd>
              </CommandItem>
              <CommandItem
                value="Check Backend Health"
                onSelect={() => runAndClose(onCheckHealth)}
              >
                <span className="flex items-center gap-2">
                  <RefreshCw className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  Check Backend Health
                </span>
              </CommandItem>
              {onOpenLogsFolder && (
                <CommandItem
                  value="Open Logs Folder Diagnostic Logs"
                  onSelect={() => runAndClose(onOpenLogsFolder)}
                >
                  <span className="flex items-center gap-2">
                    <FolderOpen className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                    Open Logs Folder
                  </span>
                </CommandItem>
              )}
              <CommandItem
                value="Replay Welcome Onboarding Tour"
                onSelect={() => runAndClose(onReplayOnboarding)}
              >
                <span className="flex items-center gap-2">
                  <Sparkles className="h-3.5 w-3.5 text-[var(--text-muted)]" />
                  Replay Welcome Tour
                </span>
                <RotateCcw className="h-3 w-3 text-[var(--text-muted)]" />
              </CommandItem>
            </CommandGroup>
          </CommandList>
        </Command>
      </DialogContent>
    </Dialog>
  );
}
