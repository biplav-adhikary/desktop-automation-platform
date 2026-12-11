import { cn } from "@/lib/cn";

export interface AmbientAuroraProps {
  className?: string;
}

/**
 * Curated React Bits-inspired low-opacity aurora gradient mesh.
 * Restricted strictly to the first-time onboarding backdrop per Spec 0004.
 */
export function AmbientAurora({ className }: AmbientAuroraProps) {
  return (
    <div
      aria-hidden="true"
      className={cn(
        "pointer-events-none absolute inset-0 overflow-hidden",
        className,
      )}
    >
      <div
        className="dap-aurora-blob absolute -top-28 left-1/4 h-[440px] w-[440px] rounded-full blur-3xl"
        style={{
          background:
            "radial-gradient(circle, var(--aurora-color-1) 0%, transparent 70%)",
          opacity: "var(--aurora-opacity-1)",
        }}
      />
      <div
        className="dap-aurora-blob absolute -bottom-28 right-1/4 h-[420px] w-[420px] rounded-full blur-3xl"
        style={{
          background:
            "radial-gradient(circle, var(--aurora-color-2) 0%, transparent 70%)",
          opacity: "var(--aurora-opacity-2)",
          animationDelay: "-5s",
        }}
      />
    </div>
  );
}
