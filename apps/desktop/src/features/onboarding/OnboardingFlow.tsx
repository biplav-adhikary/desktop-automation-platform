import { AnimatePresence, motion } from "motion/react";
import { ArrowLeft, ArrowRight, Zap } from "lucide-react";
import { useEffect, useState } from "react";
import type {
  BackendStatusSnapshot,
  EngineStatusDto,
} from "@/api/backendClient";
import { AmbientAurora } from "@/components/effects/AmbientAurora";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import { getPlatformInfo } from "@/lib/platform";
import { ReadinessStep } from "./ReadinessStep";
import { TrustSafetyStep } from "./TrustSafetyStep";
import { WelcomeStep } from "./WelcomeStep";

export interface OnboardingFlowProps {
  backendStatus: BackendStatusSnapshot | null;
  engineStatus: EngineStatusDto | null;
  tauriAvailable: boolean;
  onRefreshHealth: () => void;
  onComplete: () => void;
}

export function OnboardingFlow({
  backendStatus,
  engineStatus,
  tauriAvailable,
  onRefreshHealth,
  onComplete,
}: OnboardingFlowProps) {
  const [step, setStep] = useState<1 | 2 | 3>(1);
  const platform = getPlatformInfo(engineStatus?.permissions.platform);

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        onComplete();
      }
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [onComplete]);

  const handleNext = () => {
    if (step === 1) setStep(2);
    else if (step === 2) setStep(3);
    else onComplete();
  };

  const handleBack = () => {
    if (step === 3) setStep(2);
    else if (step === 2) setStep(1);
  };

  return (
    <div
      className="relative h-screen overflow-y-auto overflow-x-hidden overscroll-contain bg-[var(--bg-app)] text-[var(--text-primary)]"
      aria-label="Welcome onboarding"
    >
      <AmbientAurora className="fixed" />

      <div className="relative z-10 flex min-h-full flex-col justify-between p-5 sm:px-8 sm:py-5">
        <header className="flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-xl bg-gradient-to-br from-indigo-500 to-indigo-600 text-white shadow-[var(--shadow-inset)]">
              <Zap className="h-4 w-4" />
            </div>
            <span className="text-sm font-semibold tracking-tight">
              Automate
            </span>
            <Badge variant="neutral">Local-First</Badge>
          </div>

          <Button variant="ghost" size="sm" onClick={onComplete}>
            Skip tour
          </Button>
        </header>

        <main className="mx-auto my-4 flex w-full max-w-[680px] flex-col rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] p-6 shadow-[var(--shadow-inset),var(--shadow-elevated,0_16px_40px_rgba(15,23,42,0.12))] sm:px-8 sm:py-7">
          <div className="min-h-[436px]">
            <AnimatePresence mode="wait" initial={false}>
              <motion.div
                key={step}
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.18, ease: "easeOut" }}
              >
                {step === 1 && <WelcomeStep />}
                {step === 2 && <TrustSafetyStep platform={platform} />}
                {step === 3 && (
                  <ReadinessStep
                    backendStatus={backendStatus}
                    engineStatus={engineStatus}
                    tauriAvailable={tauriAvailable}
                    platform={platform}
                    onRefreshHealth={onRefreshHealth}
                  />
                )}
              </motion.div>
            </AnimatePresence>
          </div>

          <div className="mt-5 flex items-center justify-between border-t border-[var(--border-subtle)] pt-4">
            <div
              className="flex items-center gap-0.5"
              role="tablist"
              aria-label="Onboarding steps"
            >
              {([1, 2, 3] as const).map((n) => (
                <button
                  key={n}
                  type="button"
                  role="tab"
                  aria-selected={step === n}
                  aria-label={`Step ${n}`}
                  onClick={() => setStep(n)}
                  className="group flex items-center justify-center rounded-full p-1.5 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]"
                >
                  <span
                    className={cn(
                      "block h-1.5 rounded-full transition-all",
                      step === n
                        ? "w-7 bg-[var(--accent-primary)]"
                        : "w-2 bg-[var(--border-strong)] group-hover:bg-[var(--text-muted)]",
                    )}
                  />
                </button>
              ))}
            </div>

            <div className="flex items-center gap-2">
              {step > 1 && (
                <Button variant="secondary" onClick={handleBack}>
                  <ArrowLeft className="h-3.5 w-3.5" />
                  Back
                </Button>
              )}
              <Button variant="primary" onClick={handleNext}>
                {step === 1
                  ? "Get Started"
                  : step === 2
                    ? "Continue"
                    : "Explore Workflows"}
                <ArrowRight className="h-3.5 w-3.5" />
              </Button>
            </div>
          </div>
        </main>

        <footer className="text-center text-xs text-[var(--text-muted)]">
          You can replay this tour anytime in Settings → Welcome Tour.
        </footer>
      </div>
    </div>
  );
}
