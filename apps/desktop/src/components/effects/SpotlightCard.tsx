import type { HTMLAttributes, MouseEvent } from "react";
import { useCallback, useRef } from "react";
import { useReducedMotion } from "@/hooks/useReducedMotion";
import { cn } from "@/lib/cn";

export interface SpotlightCardProps extends HTMLAttributes<HTMLDivElement> {
  disabled?: boolean;
}

/**
 * Curated React Bits-inspired cursor-tracking spotlight card.
 * Automatically disables pointer tracking when `prefers-reduced-motion` is enabled.
 */
export function SpotlightCard({
  className,
  disabled = false,
  onMouseMove,
  children,
  ...props
}: SpotlightCardProps) {
  const ref = useRef<HTMLDivElement | null>(null);
  const reducedMotion = useReducedMotion();

  const handleMouseMove = useCallback(
    (event: MouseEvent<HTMLDivElement>) => {
      if (!disabled && !reducedMotion && ref.current) {
        const rect = ref.current.getBoundingClientRect();
        ref.current.style.setProperty("--mx", `${event.clientX - rect.left}px`);
        ref.current.style.setProperty("--my", `${event.clientY - rect.top}px`);
      }
      onMouseMove?.(event);
    },
    [disabled, reducedMotion, onMouseMove],
  );

  return (
    <div
      ref={ref}
      onMouseMove={handleMouseMove}
      className={cn(
        "dap-spotlight-card rounded-2xl border border-[var(--border-default)] bg-[var(--bg-surface)] shadow-[var(--shadow-card)]",
        className,
      )}
      {...props}
    >
      {children}
    </div>
  );
}
