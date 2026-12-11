import * as React from "react";
import { cva, type VariantProps } from "class-variance-authority";
import { cn } from "@/lib/cn";

const badgeVariants = cva(
  "inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[11px] font-medium leading-4 whitespace-nowrap transition-colors",
  {
    variants: {
      variant: {
        neutral:
          "bg-[var(--bg-surface)] text-[var(--text-secondary)] border border-[var(--border-default)]",
        accent:
          "bg-[var(--accent-soft)] text-[var(--accent-primary-hover)] border border-[var(--accent-border)]",
        success:
          "bg-[var(--status-success-soft)] text-[var(--status-success)] border border-[var(--status-success-border)]",
        warning:
          "bg-[var(--status-warning-soft)] text-[var(--status-warning)] border border-[var(--status-warning-border)]",
        danger:
          "bg-[var(--status-danger-soft)] text-[var(--status-danger)] border border-[var(--status-danger-border)]",
        info: "bg-[var(--status-info-soft)] text-[var(--status-info)] border border-[var(--status-info-border)]",
        violet:
          "bg-[var(--status-violet-soft)] text-[var(--status-violet)] border border-[var(--status-violet-border)]",
      },
    },
    defaultVariants: {
      variant: "neutral",
    },
  },
);

export interface BadgeProps
  extends
    React.HTMLAttributes<HTMLSpanElement>,
    VariantProps<typeof badgeVariants> {}

export function Badge({ className, variant, ...props }: BadgeProps) {
  return (
    <span className={cn(badgeVariants({ variant }), className)} {...props} />
  );
}
