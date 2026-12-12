import {
  Check,
  ChevronDown,
  ChevronUp,
  Cpu,
  KeyRound,
  Loader2,
  RotateCw,
  Settings,
  Sparkles,
  WifiOff,
} from "lucide-react";
import { motion } from "motion/react";
import { useContext, useEffect, useState } from "react";
import type { ExecutionResponse } from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ModelConfigContext } from "@/features/models/ModelConfigProvider";
import { useReducedMotion } from "@/hooks/useReducedMotion";
import { cn } from "@/lib/cn";

export type ExecutionErrorRecord = NonNullable<ExecutionResponse["error"]>;

export type AiFailureMood =
  "rate_limited" | "overloaded" | "timeout" | "auth" | "unavailable";

const AI_ERROR_CODES = new Set([
  "MODEL_RATE_LIMITED",
  "MODEL_UNAVAILABLE",
  "MODEL_AUTH_FAILED",
  "MODEL_NOT_CONFIGURED",
  "MODEL_INVALID_OUTPUT",
]);

/** Detects whether an execution error originated from the AI model/provider layer. */
export function isAiModelError(
  error: ExecutionErrorRecord | null | undefined,
): boolean {
  if (!error) return false;
  if (error.code && AI_ERROR_CODES.has(error.code)) {
    return true;
  }
  const haystack = `${error.code ?? ""} ${error.message ?? ""}`.toLowerCase();
  return (
    haystack.includes("rate limit") ||
    haystack.includes("429") ||
    haystack.includes("resource_exhausted") ||
    haystack.includes("503") ||
    haystack.includes("high demand") ||
    haystack.includes("quota")
  );
}

export function classifyAiFailureMood(
  error: ExecutionErrorRecord,
): AiFailureMood {
  const code = (error.code ?? "").toUpperCase();
  const msg = (error.message ?? "").toLowerCase();
  const text = `${code} ${msg}`.toLowerCase();

  if (
    code === "MODEL_RATE_LIMITED" ||
    text.includes("429") ||
    text.includes("rate limit") ||
    text.includes("resource_exhausted") ||
    text.includes("quota")
  ) {
    return "rate_limited";
  }
  if (msg.includes("timed out") || msg.includes("timeout")) {
    return "timeout";
  }
  if (
    msg.includes("503") ||
    msg.includes("high demand") ||
    msg.includes("overloaded") ||
    msg.includes("service unavailable")
  ) {
    return "overloaded";
  }
  if (code === "MODEL_AUTH_FAILED" || code === "MODEL_NOT_CONFIGURED") {
    return "auth";
  }
  return "unavailable";
}

interface MoodCopy {
  badge: string;
  headline: string;
  subtitle: string;
  cooldownSeconds: number;
  tone: "warning" | "danger" | "violet";
}

function getMoodCopy(mood: AiFailureMood): MoodCopy {
  switch (mood) {
    case "rate_limited":
      return {
        badge: "Rate Limit Hit",
        headline: "Whoa — the AI highway is jammed!",
        subtitle:
          "Your provider's free-tier or requests-per-minute limit kicked in. Don't worry — none of your files were touched.",
        cooldownSeconds: 15,
        tone: "warning",
      };
    case "overloaded":
      return {
        badge: "High Demand · 503",
        headline: "The AI servers are sweating right now",
        subtitle:
          "This model is experiencing a temporary traffic spike. Give it a quick breather, switch to a faster model below, or run offline with Ollama.",
        cooldownSeconds: 12,
        tone: "warning",
      };
    case "timeout":
      return {
        badge: "Model Timed Out",
        headline: "The AI got lost in thought",
        subtitle:
          "The model took too long to respond before returning a structured plan. Switching to a faster low-thinking model usually fixes this immediately.",
        cooldownSeconds: 0,
        tone: "violet",
      };
    case "auth":
      return {
        badge: "Authentication Needed",
        headline: "The AI provider didn't recognize that key",
        subtitle:
          "Check your saved API key or biometric unlock status in Settings, then retry with one click.",
        cooldownSeconds: 0,
        tone: "danger",
      };
    case "unavailable":
      return {
        badge: "Model Unavailable",
        headline: "Couldn't reach the AI model right now",
        subtitle:
          "The model may be offline, deprecated, or unreachable. Try switching models below or verifying your connection in Settings.",
        cooldownSeconds: 0,
        tone: "danger",
      };
  }
}

/**
 * Custom animated vector mascot expressing frustration / overheating on rate limits & 503s.
 * Respects `prefers-reduced-motion` cleanly.
 */
function FrustratedBotArtwork({
  mood,
  reducedMotion,
}: {
  mood: AiFailureMood;
  reducedMotion: boolean;
}) {
  const isOverheated = mood === "rate_limited" || mood === "overloaded";
  const isAuth = mood === "auth";

  const accentStroke = isOverheated
    ? "var(--status-warning)"
    : isAuth
      ? "var(--status-danger)"
      : "var(--status-violet)";

  const glowColor = isOverheated
    ? "var(--status-warning-soft)"
    : isAuth
      ? "var(--status-danger-soft)"
      : "var(--status-violet-soft)";

  return (
    <div
      aria-hidden="true"
      className="relative flex h-28 w-28 shrink-0 items-center justify-center select-none"
    >
      {/* Ambient pulsing heat / alert halo */}
      <motion.div
        className="absolute inset-2 rounded-full blur-xl"
        style={{ backgroundColor: glowColor }}
        animate={
          reducedMotion
            ? undefined
            : {
                scale: [0.92, 1.12, 0.92],
                opacity: [0.65, 1, 0.65],
              }
        }
        transition={{ duration: 2.2, repeat: Infinity, ease: "easeInOut" }}
      />

      <svg
        viewBox="0 0 120 120"
        className="relative z-10 h-28 w-28 overflow-visible"
        fill="none"
      >
        {/* Rising steam puffs on rate-limit / overloaded */}
        {isOverheated && (
          <>
            <motion.path
              d="M28 42 C22 34, 29 26, 23 18"
              stroke={accentStroke}
              strokeWidth="2.6"
              strokeLinecap="round"
              animate={
                reducedMotion
                  ? undefined
                  : { y: [4, -7, 4], opacity: [0.25, 0.95, 0.25] }
              }
              transition={{
                duration: 1.6,
                repeat: Infinity,
                ease: "easeInOut",
              }}
            />
            <motion.path
              d="M92 42 C98 34, 91 26, 97 18"
              stroke={accentStroke}
              strokeWidth="2.6"
              strokeLinecap="round"
              animate={
                reducedMotion
                  ? undefined
                  : { y: [4, -8, 4], opacity: [0.2, 0.9, 0.2] }
              }
              transition={{
                duration: 1.8,
                delay: 0.35,
                repeat: Infinity,
                ease: "easeInOut",
              }}
            />
            <motion.circle
              cx="19"
              cy="28"
              r="3.2"
              fill={accentStroke}
              animate={
                reducedMotion
                  ? undefined
                  : { y: [2, -9], opacity: [0.8, 0], scale: [0.8, 1.35] }
              }
              transition={{ duration: 1.5, repeat: Infinity, ease: "easeOut" }}
            />
            <motion.circle
              cx="101"
              cy="26"
              r="3.2"
              fill={accentStroke}
              animate={
                reducedMotion
                  ? undefined
                  : { y: [2, -10], opacity: [0.8, 0], scale: [0.8, 1.35] }
              }
              transition={{
                duration: 1.7,
                delay: 0.45,
                repeat: Infinity,
                ease: "easeOut",
              }}
            />
          </>
        )}

        {/* Wobbling / trembling bot head */}
        <motion.g
          style={{ transformOrigin: "60px 66px" }}
          animate={
            reducedMotion
              ? undefined
              : isOverheated
                ? {
                    rotate: [0, -2.5, 2.5, -1.8, 1.8, 0],
                    y: [0, -1.5, 0, -1, 0],
                  }
                : {
                    y: [0, -3, 0],
                  }
          }
          transition={{
            duration: isOverheated ? 1.4 : 2.6,
            repeat: Infinity,
            repeatDelay: isOverheated ? 0.6 : 0,
            ease: "easeInOut",
          }}
        >
          {/* Antenna */}
          <line
            x1="60"
            y1="20"
            x2="60"
            y2="34"
            stroke="var(--border-strong)"
            strokeWidth="3"
            strokeLinecap="round"
          />
          <motion.circle
            cx="60"
            cy="16"
            r="5.5"
            fill={accentStroke}
            animate={
              reducedMotion
                ? undefined
                : { opacity: [1, 0.35, 1], scale: [1, 1.18, 1] }
            }
            transition={{ duration: 0.9, repeat: Infinity, ease: "easeInOut" }}
          />

          {/* Side ears / vents */}
          <rect
            x="19"
            y="54"
            width="7"
            height="20"
            rx="3.5"
            fill="var(--bg-elevated)"
            stroke="var(--border-strong)"
            strokeWidth="2"
          />
          <rect
            x="94"
            y="54"
            width="7"
            height="20"
            rx="3.5"
            fill="var(--bg-elevated)"
            stroke="var(--border-strong)"
            strokeWidth="2"
          />

          {/* Head chassis */}
          <rect
            x="27"
            y="34"
            width="66"
            height="56"
            rx="16"
            fill="var(--bg-surface)"
            stroke={accentStroke}
            strokeWidth="2.5"
          />

          {/* Face visor */}
          <rect
            x="35"
            y="43"
            width="50"
            height="32"
            rx="10"
            fill="var(--bg-canvas)"
            stroke="var(--border-subtle)"
            strokeWidth="1.5"
          />

          {/* Expressive frustrated eyes (`> <`) for rate-limit/overloaded, or (`x x` / `?`) */}
          {isOverheated ? (
            <>
              {/* Left > eye */}
              <path
                d="M44 52 L52 57 L44 62"
                stroke={accentStroke}
                strokeWidth="2.8"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
              {/* Right < eye */}
              <path
                d="M76 52 L68 57 L76 62"
                stroke={accentStroke}
                strokeWidth="2.8"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
              {/* Wavy exasperated mouth */}
              <path
                d="M47 68 Q51 64 55 68 T63 68 T71 68"
                stroke="var(--text-secondary)"
                strokeWidth="2.2"
                strokeLinecap="round"
              />
            </>
          ) : isAuth ? (
            <>
              <circle cx="48" cy="56" r="3.5" fill={accentStroke} />
              <circle cx="72" cy="56" r="3.5" fill={accentStroke} />
              <path
                d="M49 67 Q60 62 71 67"
                stroke="var(--text-secondary)"
                strokeWidth="2.2"
                strokeLinecap="round"
              />
            </>
          ) : (
            <>
              <circle
                cx="48"
                cy="56"
                r="4"
                stroke={accentStroke}
                strokeWidth="2.4"
              />
              <circle
                cx="72"
                cy="56"
                r="4"
                stroke={accentStroke}
                strokeWidth="2.4"
              />
              <line
                x1="51"
                y1="67"
                x2="69"
                y2="67"
                stroke="var(--text-secondary)"
                strokeWidth="2.2"
                strokeLinecap="round"
              />
            </>
          )}

          {/* Bottom heat / throttle meter bar */}
          <rect
            x="40"
            y="81"
            width="40"
            height="4"
            rx="2"
            fill="var(--border-subtle)"
          />
          <motion.rect
            x="40"
            y="81"
            width="32"
            height="4"
            rx="2"
            fill={accentStroke}
            animate={
              reducedMotion ? undefined : { width: [18, 38, 24, 36, 18] }
            }
            transition={{ duration: 2, repeat: Infinity, ease: "easeInOut" }}
          />
        </motion.g>

        {/* Ground shadow */}
        <ellipse
          cx="60"
          cy="104"
          rx="26"
          ry="4.5"
          fill="var(--border-default)"
          opacity="0.45"
        />
      </svg>
    </div>
  );
}

export interface AiErrorFallbackCardProps {
  error: ExecutionErrorRecord;
  retrying?: boolean;
  onRetry?: () => void;
  onOpenSettings?: () => void;
  compact?: boolean;
}

/**
 * Friendly, animated recovery surface shown when an AI workflow hits rate limits (429),
 * high-demand spikes (503), timeouts, or auth issues. Offers live cooldown countdown,
 * inline model switching saved straight to SQLite, and 1-click retry.
 */
export function AiErrorFallbackCard({
  error,
  retrying = false,
  onRetry,
  onOpenSettings,
  compact = false,
}: AiErrorFallbackCardProps) {
  const reducedMotion = useReducedMotion();
  const modelCtx = useContext(ModelConfigContext);

  const mood = classifyAiFailureMood(error);
  const copy = getMoodCopy(mood);

  const [remainingSeconds, setRemainingSeconds] = useState<number>(
    copy.cooldownSeconds,
  );
  const [showDetails, setShowDetails] = useState<boolean>(false);
  const [switchedModelName, setSwitchedModelName] = useState<string | null>(
    null,
  );

  useEffect(() => {
    setRemainingSeconds(copy.cooldownSeconds);
    setSwitchedModelName(null);
  }, [copy.cooldownSeconds, error.code, error.message]);

  useEffect(() => {
    if (remainingSeconds <= 0) return;
    const timer = window.setInterval(() => {
      setRemainingSeconds((prev) => (prev <= 1 ? 0 : prev - 1));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [remainingSeconds]);

  const activeModel = modelCtx?.activeModel ?? null;
  const activeProviderDescriptor =
    activeModel && modelCtx
      ? modelCtx.getProviderDescriptor(activeModel.providerId)
      : null;
  const availableModels = activeProviderDescriptor?.models ?? [];
  const activeModelInCatalog = availableModels.some(
    (m) => m.modelId === activeModel?.modelId,
  );

  const handleQuickSwitchModel = (nextModelId: string) => {
    if (
      !modelCtx ||
      !activeModel ||
      !nextModelId ||
      nextModelId === activeModel.modelId
    ) {
      return;
    }
    setSwitchedModelName(null);
    modelCtx.saveConfig(
      {
        providerId: activeModel.providerId,
        modelId: nextModelId,
        baseUrl: activeModel.baseUrl ?? null,
        apiKey: null,
        keyLabel: null,
        activate: true,
        privacyAcknowledged:
          activeModel.locality === "LOCAL" || activeModel.privacyAcknowledged,
      },
      () => {
        setSwitchedModelName(
          modelCtx.resolveModelDisplayName(activeModel.providerId, nextModelId),
        );
      },
    );
  };

  const progressPct =
    copy.cooldownSeconds > 0
      ? Math.round(
          ((copy.cooldownSeconds - remainingSeconds) / copy.cooldownSeconds) *
            100,
        )
      : 100;

  const borderClass =
    copy.tone === "warning"
      ? "border-[var(--status-warning-border)]"
      : copy.tone === "violet"
        ? "border-[var(--status-violet-border)]"
        : "border-[var(--status-danger-border)]";

  return (
    <section
      role="alert"
      aria-label={copy.headline}
      className={cn(
        "relative overflow-hidden rounded-2xl border bg-[var(--bg-surface)] shadow-[var(--shadow-card)]",
        borderClass,
        compact ? "p-4" : "p-5 sm:p-6",
      )}
    >
      <div
        className={cn(
          "flex flex-col gap-5",
          !compact && "sm:flex-row sm:items-center",
        )}
      >
        {/* Expressive animated illustration */}
        <div className="flex justify-center sm:justify-start">
          <FrustratedBotArtwork mood={mood} reducedMotion={reducedMotion} />
        </div>

        {/* Human-friendly explanation & actions */}
        <div className="min-w-0 flex-1 space-y-3">
          <div className="flex flex-wrap items-center gap-2">
            <Badge
              variant={
                copy.tone === "warning"
                  ? "warning"
                  : copy.tone === "violet"
                    ? "violet"
                    : "danger"
              }
            >
              {mood === "auth" ? (
                <KeyRound className="h-3 w-3" />
              ) : mood === "unavailable" ? (
                <WifiOff className="h-3 w-3" />
              ) : (
                <Sparkles className="h-3 w-3" />
              )}
              {copy.badge}
            </Badge>

            {activeModel && modelCtx && (
              <Badge variant="neutral">
                <Cpu className="h-3 w-3" />
                {modelCtx.resolveModelDisplayName(
                  activeModel.providerId,
                  activeModel.modelId,
                )}
              </Badge>
            )}
          </div>

          <div>
            <h3 className="text-[15px] font-semibold tracking-[-0.01em] text-[var(--text-primary)]">
              {copy.headline}
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-[var(--text-secondary)]">
              {copy.subtitle}
            </p>
          </div>

          {/* Live Cooldown Meter for Rate-Limited / High-Demand Spikes */}
          {copy.cooldownSeconds > 0 && (
            <div className="space-y-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3 py-2.5">
              <div className="flex items-center justify-between text-[11px]">
                <span className="font-medium text-[var(--text-secondary)]">
                  {remainingSeconds > 0
                    ? `Suggested cooldown: ${remainingSeconds}s`
                    : "Cooldown complete — ready to retry!"}
                </span>
                <span className="font-mono tabular-nums text-[var(--text-muted)]">
                  {progressPct}%
                </span>
              </div>
              <div className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--border-subtle)]">
                <div
                  className="h-full rounded-full transition-all duration-700 ease-out"
                  style={{
                    width: `${progressPct}%`,
                    backgroundColor:
                      remainingSeconds === 0
                        ? "var(--status-success)"
                        : "var(--status-warning)",
                  }}
                />
              </div>
            </div>
          )}

          {/* Quick Recovery Bar: Inline Model Switch + 1-Click Retry + Settings */}
          <div className="flex flex-wrap items-center gap-2 pt-0.5">
            {onRetry && (
              <Button
                type="button"
                size="sm"
                variant="primary"
                disabled={retrying || modelCtx?.savingConfig}
                onClick={onRetry}
              >
                {retrying ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin" />
                ) : (
                  <RotateCw className="h-3.5 w-3.5" />
                )}
                {retrying
                  ? "Retrying…"
                  : remainingSeconds > 0
                    ? "Retry Now"
                    : "Retry Workflow"}
              </Button>
            )}

            {activeModel && availableModels.length > 1 && modelCtx && (
              <div className="flex items-center gap-1.5">
                <select
                  aria-label="Switch AI model to recover"
                  value={activeModel.modelId}
                  disabled={modelCtx.savingConfig}
                  onChange={(e) => handleQuickSwitchModel(e.target.value)}
                  className="h-8 rounded-lg border border-[var(--border-default)] bg-[var(--bg-canvas)] px-2.5 text-xs text-[var(--text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-primary)]"
                >
                  {!activeModelInCatalog && (
                    <option value={activeModel.modelId}>
                      {activeModel.modelId} (Current)
                    </option>
                  )}
                  {availableModels.map((m) => (
                    <option key={m.modelId} value={m.modelId}>
                      Switch to {m.displayName}
                    </option>
                  ))}
                </select>
                {modelCtx.savingConfig && (
                  <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--text-muted)]" />
                )}
                {!modelCtx.savingConfig && switchedModelName && (
                  <span className="inline-flex items-center gap-1 text-[11px] font-medium text-[var(--status-success)]">
                    <Check className="h-3 w-3" />
                    Saved {switchedModelName}
                  </span>
                )}
              </div>
            )}

            {onOpenSettings && (
              <Button
                type="button"
                size="sm"
                variant="secondary"
                onClick={onOpenSettings}
              >
                <Settings className="h-3.5 w-3.5" />
                Provider &amp; Keys
              </Button>
            )}
          </div>

          {/* Collapsible Technical Error Details */}
          <div className="pt-1">
            <button
              type="button"
              onClick={() => setShowDetails((prev) => !prev)}
              className="inline-flex cursor-pointer items-center gap-1 text-[11px] font-medium text-[var(--text-muted)] hover:text-[var(--text-secondary)]"
            >
              {showDetails ? (
                <ChevronUp className="h-3 w-3" />
              ) : (
                <ChevronDown className="h-3 w-3" />
              )}
              {showDetails
                ? "Hide technical details"
                : "Show technical details"}
            </button>

            {showDetails && (
              <div className="mt-2 space-y-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] p-3 font-mono text-[11px] text-[var(--text-secondary)]">
                {error.code && (
                  <div>
                    <span className="text-[var(--text-muted)]">Code: </span>
                    {error.code}
                  </div>
                )}
                <div className="break-words">
                  <span className="text-[var(--text-muted)]">Detail: </span>
                  {error.message}
                </div>
                {error.recoveryHint && (
                  <div className="break-words">
                    <span className="text-[var(--text-muted)]">Hint: </span>
                    {error.recoveryHint}
                  </div>
                )}
              </div>
            )}
          </div>
        </div>
      </div>
    </section>
  );
}
