# Milestone 9.5 — Windows Platform Parity & Hidden Cross-Platform Pitfalls

## Why We Paused Before Milestone 10
Before shipping another workflow, we audited every layer (`crates/native-interaction`, `apps/desktop/src-tauri`, `services/orchestrator`, `apps/desktop/src`, and `scripts/`) for macOS-only assumptions. Even our existing filesystem workflows had subtle Windows bugs waiting to bite real users.

## The Big Pitfalls We Found & How We Solved Them

1. **Windows ran on `MockPlatformAdapter`:**
   - Everything outside `#[cfg(target_os = "macos")]` fell back to fake macOS windows and 1×1 screenshots.
   - **Fix:** Added a full `platform/windows/` adapter reusing `windows = "0.62"` and `png = "0.18"` — **already in `Cargo.lock`** via Tauri 2 (zero extra crate bloat!).
2. **`std::fs::canonicalize()` returns `\\?\C:\...` verbatim prefixes:**
   - Those leak into React UI fields, break `explorer.exe /select,`, and mismatch non-verbatim paths in Java.
   - **Fix:** Centralized `strip_windows_verbatim_prefix` / `normalize_canonical_path` in `scope.rs` (preserving paths > 248 chars so Windows long-path APIs still work).
3. **`explorer.exe` returns exit code `1` on success, and `cmd /C start` is unsafe:**
   - Checking `explorer.exe`'s status reported false errors on Reveal / Open Logs Folder; `cmd /C start` flashes a console and parses shell metacharacters (`&`, `^`, `%`) in filenames like `AT&T_Bill.pdf`.
   - **Fix:** Replaced both with Win32 `SHOpenFolderAndSelectItems` and `ShellExecuteW` directly — zero subprocess, zero shell, zero console flash.
4. **Data directory split-brain (3 locations on Windows!):**
   - Java SQLite used `~/.local/share/...`, `scripts/db.mjs` used Roaming `%APPDATA%` (unsafe for SQLite WAL), and Rust diagnostics used `%LOCALAPPDATA%`.
   - **Fix:** Unified Java, Rust, and `scripts/db.mjs` on `%LOCALAPPDATA%\DesktopAutomationPlatform\`.
5. **NTFS edge cases:**
   - `desktop.ini` / `Thumbs.db` are often marked read-only (causing `remove_file` `PermissionDenied` in `rmdir_if_empty`), `std::fs::rename` fails if destination exists (both `move_entry(..., overwrite=true)` and log rotation), and Windows reserves `CON`, `PRN`, `AUX`, `NUL`, `COM1-9`, `LPT1-9`.
   - **Fix:** Clear read-only before removing disposable OS metadata, use `MoveFileExW(MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH)` on Windows overwrite moves, remove `.log.1` before rotating, and guard reserved names + trailing dots in `OrganizationPathSafety.java`.
6. **Canonical Accessibility Role Vocabulary:**
   - Rather than branching Java's `AxContextSerializer` and every workflow on macOS vs. Windows roles, `windows/uia.rs` maps Win32 `UIA_CONTROLTYPE_ID` + `CurrentAriaRole` + `CurrentIsPassword` into our canonical `AX*` vocabulary (`AXWebArea`, `AXHeading`, `AXStaticText`, `AXSecureTextField` with `value: None`).
7. **Zero-Drift Testing Across Operating Systems:**
   - All pure-logic Windows helpers (MOTW `:Zone.Identifier` parser, UIA → `AX*` mapper, VK code mapper, virtual-desktop coordinate normalization, exe → bundle ID mapping, verbatim prefix stripper) live in non-`cfg`-gated modules so macOS and Linux CI test them alongside Windows MSVC CI.
