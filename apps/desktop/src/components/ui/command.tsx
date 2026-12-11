import { Command as Cmdk } from "cmdk";
import { Search } from "lucide-react";
import type { ComponentPropsWithoutRef } from "react";
import { cn } from "@/lib/cn";

export function Command({
  className,
  ...props
}: ComponentPropsWithoutRef<typeof Cmdk>) {
  return (
    <Cmdk
      className={cn(
        "flex h-full w-full flex-col overflow-hidden rounded-2xl bg-[var(--bg-elevated)] text-[var(--text-primary)]",
        className,
      )}
      {...props}
    />
  );
}

export function CommandInput({
  className,
  ...props
}: ComponentPropsWithoutRef<typeof Cmdk.Input>) {
  return (
    <div className="flex items-center gap-2.5 border-b border-[var(--border-subtle)] px-4 py-3">
      <Search className="h-4 w-4 shrink-0 text-[var(--text-muted)]" />
      <Cmdk.Input
        className={cn(
          "flex w-full bg-transparent text-sm text-[var(--text-primary)] placeholder:text-[var(--text-muted)] outline-none disabled:cursor-not-allowed disabled:opacity-50",
          className,
        )}
        {...props}
      />
      <kbd className="rounded border border-[var(--border-default)] bg-[var(--bg-canvas)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--text-secondary)]">
        Esc
      </kbd>
    </div>
  );
}

export function CommandList({
  className,
  ...props
}: ComponentPropsWithoutRef<typeof Cmdk.List>) {
  return (
    <Cmdk.List
      className={cn("max-h-80 overflow-y-auto p-2", className)}
      {...props}
    />
  );
}

export function CommandEmpty({
  className,
  ...props
}: ComponentPropsWithoutRef<typeof Cmdk.Empty>) {
  return (
    <Cmdk.Empty
      className={cn(
        "py-8 text-center text-xs text-[var(--text-muted)]",
        className,
      )}
      {...props}
    />
  );
}

export function CommandGroup({
  className,
  ...props
}: ComponentPropsWithoutRef<typeof Cmdk.Group>) {
  return (
    <Cmdk.Group
      className={cn(
        "overflow-hidden py-1 text-[var(--text-primary)] [&_[cmdk-group-heading]]:px-2.5 [&_[cmdk-group-heading]]:py-1.5 [&_[cmdk-group-heading]]:text-[11px] [&_[cmdk-group-heading]]:font-semibold [&_[cmdk-group-heading]]:uppercase [&_[cmdk-group-heading]]:tracking-wider [&_[cmdk-group-heading]]:text-[var(--text-muted)]",
        className,
      )}
      {...props}
    />
  );
}

export function CommandItem({
  className,
  ...props
}: ComponentPropsWithoutRef<typeof Cmdk.Item>) {
  return (
    <Cmdk.Item
      className={cn(
        "relative flex cursor-pointer select-none items-center justify-between gap-2 rounded-lg px-2.5 py-2 text-xs text-[var(--text-primary)] outline-none transition-colors data-[selected=true]:bg-[var(--accent-soft)] data-[selected=true]:text-[var(--text-primary)] data-[disabled=true]:pointer-events-none data-[disabled=true]:opacity-50",
        className,
      )}
      {...props}
    />
  );
}
