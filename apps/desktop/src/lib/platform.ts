export type PlatformOs = "macos" | "windows" | "linux";

export interface PlatformInfo {
  os: PlatformOs;
  osName: "macOS" | "Windows" | "Linux";
  deviceLabel: "Mac" | "PC" | "computer";
  isMac: boolean;
  isWindows: boolean;
  isLinux: boolean;
  shortcutKey: (key: string) => string;
  exampleFolderPath: string;
  exampleFilePath: string;
  credentialStoreName: string;
  systemSettingsName: string;
  fileManagerName: string;
  revealLabel: string;
}

function matchOsString(value: string | null | undefined): PlatformOs | null {
  if (!value) return null;
  const normalized = value.toLowerCase();
  if (normalized.includes("mac") || normalized.includes("darwin")) {
    return "macos";
  }
  if (normalized.includes("win")) {
    return "windows";
  }
  if (normalized.includes("linux") || normalized.includes("x11")) {
    return "linux";
  }
  return null;
}

/**
 * Detects the host operating system from an optional backend platform hint
 * (e.g. `engineStatus?.permissions.platform`), falling back to browser
 * `navigator` metadata.
 */
export function detectPlatformOs(platformHint?: string | null): PlatformOs {
  const fromHint = matchOsString(platformHint);
  if (fromHint) return fromHint;

  if (typeof navigator !== "undefined") {
    const nav = navigator as Navigator & {
      userAgentData?: { platform?: string };
    };
    const fromUaData = matchOsString(nav.userAgentData?.platform);
    if (fromUaData) return fromUaData;

    const fromPlatform = matchOsString(nav.platform);
    if (fromPlatform) return fromPlatform;

    const fromUa = matchOsString(nav.userAgent);
    if (fromUa) return fromUa;
  }

  return "linux";
}

export function formatShortcutKey(
  key: string,
  os: PlatformOs = detectPlatformOs(),
): string {
  return os === "macos" ? `⌘${key}` : `Ctrl+${key}`;
}

export function getPlatformInfo(platformHint?: string | null): PlatformInfo {
  const os = detectPlatformOs(platformHint);
  const isMac = os === "macos";
  const isWindows = os === "windows";
  const isLinux = os === "linux";

  const osName = isMac ? "macOS" : isWindows ? "Windows" : "Linux";
  const deviceLabel = isMac ? "Mac" : isWindows ? "PC" : "computer";
  const exampleFolderPath = isMac
    ? "/Users/you/Downloads"
    : isWindows
      ? "C:\\Users\\you\\Downloads"
      : "/home/you/Downloads";
  const exampleFilePath = isMac
    ? "/Users/you/Documents/notes.pdf"
    : isWindows
      ? "C:\\Users\\you\\Documents\\notes.pdf"
      : "/home/you/Documents/notes.pdf";
  const credentialStoreName = isMac
    ? "macOS Keychain"
    : isWindows
      ? "Windows Credential Manager"
      : "system keyring";
  const systemSettingsName = isMac
    ? "macOS System Settings"
    : isWindows
      ? "Windows Settings"
      : "System Settings";
  const fileManagerName = isMac ? "Finder" : isWindows ? "Explorer" : "Files";
  const revealLabel = isMac
    ? "Reveal in Finder"
    : isWindows
      ? "Show in Explorer"
      : "Show in Files";

  return {
    os,
    osName,
    deviceLabel,
    isMac,
    isWindows,
    isLinux,
    shortcutKey: (key: string) => formatShortcutKey(key, os),
    exampleFolderPath,
    exampleFilePath,
    credentialStoreName,
    systemSettingsName,
    fileManagerName,
    revealLabel,
  };
}
