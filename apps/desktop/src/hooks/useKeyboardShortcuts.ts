import { useEffect } from "react";

interface KeyboardShortcutHandlers {
  onOpenCommandPalette: () => void;
  onToggleSidebar: () => void;
}

export function useKeyboardShortcuts({
  onOpenCommandPalette,
  onToggleSidebar,
}: KeyboardShortcutHandlers): void {
  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (!(event.metaKey || event.ctrlKey)) return;

      if (event.key.toLowerCase() === "k") {
        event.preventDefault();
        onOpenCommandPalette();
      } else if (event.key === "\\") {
        event.preventDefault();
        onToggleSidebar();
      }
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [onOpenCommandPalette, onToggleSidebar]);
}
