import { useReducedMotion } from "@/hooks/useReducedMotion";
import { cn } from "@/lib/cn";

export interface BlurTextProps {
  text: string;
  accentFromWord?: number;
  className?: string;
}

/**
 * Curated React Bits-inspired word-by-word de-blur headline reveal.
 * Used exclusively on Onboarding Step 1; falls back immediately under reduced motion.
 */
export function BlurText({ text, accentFromWord, className }: BlurTextProps) {
  const reducedMotion = useReducedMotion();
  const words = text.split(" ");

  if (reducedMotion) {
    return (
      <span className={className}>
        {words.map((word, idx) => (
          <span
            key={`${word}-${idx}`}
            className={cn(
              accentFromWord !== undefined && idx >= accentFromWord
                ? "text-[var(--accent-primary-hover)]"
                : undefined,
            )}
          >
            {word}
            {idx < words.length - 1 ? " " : ""}
          </span>
        ))}
      </span>
    );
  }

  return (
    <span className={className}>
      {words.map((word, idx) => (
        <span key={`${word}-${idx}`}>
          <span
            className={cn(
              "dap-blur-word",
              accentFromWord !== undefined && idx >= accentFromWord
                ? "text-[var(--accent-primary-hover)]"
                : undefined,
            )}
            style={{ animationDelay: `${idx * 55}ms` }}
          >
            {word}
          </span>
          {idx < words.length - 1 ? " " : ""}
        </span>
      ))}
    </span>
  );
}
