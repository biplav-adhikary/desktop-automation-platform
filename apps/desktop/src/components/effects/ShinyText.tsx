import { useReducedMotion } from "@/hooks/useReducedMotion";
import { cn } from "@/lib/cn";

export interface ShinyTextProps {
  text: string;
  className?: string;
}

/**
 * Curated React Bits-inspired metallic sheen text sweep for subtle startup/loading states.
 * Falls back cleanly to static primary text when `prefers-reduced-motion` is enabled.
 */
export function ShinyText({ text, className }: ShinyTextProps) {
  const reducedMotion = useReducedMotion();

  if (reducedMotion) {
    return (
      <span className={cn("text-[var(--text-primary)]", className)}>
        {text}
      </span>
    );
  }

  return <span className={cn("dap-shiny-text", className)}>{text}</span>;
}
