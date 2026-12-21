import { useCallback, useEffect, useState } from "react";
import { isTauriRuntime, setWindowTheme } from "@/api/backendClient";
import { useAppStore } from "@/stores/useAppStore";

export type ThemePreference = "dark" | "light" | "system";
export type ResolvedTheme = "dark" | "light";

function getSystemTheme(): ResolvedTheme {
  if (typeof window === "undefined" || !window.matchMedia) return "dark";
  return window.matchMedia("(prefers-color-scheme: light)").matches
    ? "light"
    : "dark";
}

export function useTheme() {
  const preference = useAppStore((s) => s.theme);
  const setTheme = useAppStore((s) => s.setTheme);
  const toggleThemeStore = useAppStore((s) => s.toggleTheme);
  const [systemTheme, setSystemTheme] = useState<ResolvedTheme>(getSystemTheme);

  const resolvedTheme: ResolvedTheme =
    preference === "system" ? systemTheme : preference;

  useEffect(() => {
    if (typeof window === "undefined" || !window.matchMedia) return;
    const media = window.matchMedia("(prefers-color-scheme: light)");
    const listener = (event: MediaQueryListEvent) => {
      setSystemTheme(event.matches ? "light" : "dark");
    };
    if (typeof media.addEventListener === "function") {
      media.addEventListener("change", listener);
      return () => media.removeEventListener("change", listener);
    }
    return undefined;
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    root.classList.remove("dark", "light");
    root.classList.add(resolvedTheme);

    if (isTauriRuntime()) {
      void setWindowTheme(resolvedTheme).catch(() => {
        // Best-effort native titlebar sync; keep UI theme responsive even if IPC is unavailable.
      });
    }
  }, [resolvedTheme]);

  const toggleTheme = useCallback(() => {
    toggleThemeStore(resolvedTheme);
  }, [resolvedTheme, toggleThemeStore]);

  return {
    theme: preference,
    resolvedTheme,
    setTheme,
    toggleTheme,
  };
}
