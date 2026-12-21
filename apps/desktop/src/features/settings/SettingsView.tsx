import { Monitor, Moon, RotateCcw, Sun } from "lucide-react";
import { Button } from "@/components/ui/button";
import type { ThemePreference } from "@/hooks/useTheme";
import { cn } from "@/lib/cn";
import { getPlatformInfo } from "@/lib/platform";
import { DiagnosticsSection } from "./DiagnosticsSection";
import { ModelProviderSection } from "./ModelProviderSection";

export interface SettingsViewProps {
  theme: ThemePreference;
  platformHint?: string | null;
  onChangeTheme: (theme: ThemePreference) => void;
  onReplayOnboarding: () => void;
}

const THEME_OPTIONS: Array<{
  value: ThemePreference;
  label: string;
  icon: typeof Moon;
}> = [
  { value: "dark", label: "Dark", icon: Moon },
  { value: "light", label: "Light", icon: Sun },
  { value: "system", label: "System", icon: Monitor },
];

export function SettingsView({
  theme,
  platformHint,
  onChangeTheme,
  onReplayOnboarding,
}: SettingsViewProps) {
  const platform = getPlatformInfo(platformHint);

  return (
    <div className="mx-auto max-w-3xl space-y-6 p-6 sm:p-8">
      <header>
        <h1 className="text-[22px] font-semibold leading-7 tracking-[-0.02em] text-[var(--text-primary)]">
          Settings
        </h1>
        <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
          Appearance, onboarding tour, diagnostic logging, and AI model provider
          credentials.
        </p>
      </header>

      {/* AI Model Providers & OS Keychain (state supplied via ModelConfigProvider) */}
      <ModelProviderSection platformHint={platformHint} />

      {/* General & Appearance */}
      <section className="divide-y divide-[var(--border-subtle)] rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] shadow-[var(--shadow-card)]">
        <div className="flex flex-wrap items-center justify-between gap-4 p-5">
          <div>
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              Appearance
            </h2>
            <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
              Choose Dark, Light, or follow your {platform.osName} system
              appearance.
            </p>
          </div>

          <div
            role="radiogroup"
            aria-label="Theme preference"
            className="inline-flex rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-1"
          >
            {THEME_OPTIONS.map((option) => {
              const Icon = option.icon;
              const selected = theme === option.value;
              return (
                <button
                  key={option.value}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  onClick={() => onChangeTheme(option.value)}
                  className={cn(
                    "inline-flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)] cursor-pointer",
                    selected
                      ? "border-[var(--border-subtle)] bg-[var(--bg-elevated)] text-[var(--text-primary)] shadow-sm"
                      : "border-transparent text-[var(--text-secondary)] hover:text-[var(--text-primary)]",
                  )}
                >
                  <Icon className="h-3.5 w-3.5" />
                  {option.label}
                </button>
              );
            })}
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-4 p-5">
          <div>
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">
              Welcome Tour
            </h2>
            <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
              Replay the first-time onboarding walkthrough anytime.
            </p>
          </div>

          <Button variant="secondary" size="sm" onClick={onReplayOnboarding}>
            <RotateCcw className="h-3.5 w-3.5" />
            Replay Welcome Tour
          </Button>
        </div>
      </section>

      {/* Diagnostic Logging & Local Log Files */}
      <DiagnosticsSection platformHint={platformHint} />
    </div>
  );
}
