use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
#[cfg(not(target_os = "windows"))]
use std::process::Command;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;

#[cfg(target_os = "macos")]
use tauri::menu::CheckMenuItem;
#[cfg(target_os = "macos")]
use tauri::Wry;

use crate::features::diagnostics::models::{DiagnosticsConfig, DiagnosticsStatus};
use crate::utils::time::current_utc_timestamp;

const HOST_LOG_MAX_BYTES: u64 = 5 * 1024 * 1024; // 5 MiB simple rotation threshold

/// Manages OS-standard application log files, persisted diagnostic verbosity preferences,
/// and synchronization with the native Help menu checkmark.
///
/// By default (`diagnostic_enabled = false`), only `WARN` and `ERROR` entries are collected.
/// Enabling diagnostic mode captures `INFO` and `DEBUG` across both the Rust host and the
/// Spring Boot orchestrator without requiring a restart.
pub struct DiagnosticsService {
    logs_dir: PathBuf,
    config_file: PathBuf,
    diagnostic_enabled: AtomicBool,
    file_lock: Mutex<()>,
    #[cfg(target_os = "macos")]
    menu_check_item: Mutex<Option<CheckMenuItem<Wry>>>,
}

impl Default for DiagnosticsService {
    fn default() -> Self {
        Self::new()
    }
}

impl DiagnosticsService {
    pub fn new() -> Self {
        let logs_dir = default_logs_dir();
        let config_file = default_config_file();
        Self::with_paths(logs_dir, config_file)
    }

    pub fn with_paths(logs_dir: PathBuf, config_file: PathBuf) -> Self {
        let _ = fs::create_dir_all(&logs_dir);
        let initial_enabled = load_config(&config_file).diagnostic_logging_enabled;
        Self {
            logs_dir,
            config_file,
            diagnostic_enabled: AtomicBool::new(initial_enabled),
            file_lock: Mutex::new(()),
            #[cfg(target_os = "macos")]
            menu_check_item: Mutex::new(None),
        }
    }

    pub fn is_diagnostic_enabled(&self) -> bool {
        self.diagnostic_enabled.load(Ordering::Relaxed)
    }

    #[cfg_attr(debug_assertions, allow(dead_code))]
    pub fn logs_dir(&self) -> &Path {
        &self.logs_dir
    }

    pub fn orchestrator_log_file(&self) -> PathBuf {
        self.logs_dir.join("orchestrator.log")
    }

    #[cfg_attr(debug_assertions, allow(dead_code))]
    pub fn orchestrator_stderr_file(&self) -> PathBuf {
        self.logs_dir.join("orchestrator-stderr.log")
    }

    pub fn host_log_file(&self) -> PathBuf {
        self.logs_dir.join("desktop-host.log")
    }

    /// Registers the native `Help -> Collect Diagnostic Logs` check menu item so toggling
    /// from Settings keeps the macOS menu bar checkmark synchronized.
    #[cfg(target_os = "macos")]
    pub fn register_menu_check_item(&self, item: CheckMenuItem<Wry>) {
        if let Ok(mut guard) = self.menu_check_item.lock() {
            *guard = Some(item);
        }
    }

    pub fn status(&self) -> DiagnosticsStatus {
        let enabled = self.is_diagnostic_enabled();
        DiagnosticsStatus {
            diagnostic_logging_enabled: enabled,
            logs_directory: self.logs_dir.display().to_string(),
            orchestrator_log_file: self.orchestrator_log_file().display().to_string(),
            host_log_file: self.host_log_file().display().to_string(),
            effective_level_summary: if enabled {
                "INFO & DEBUG (Diagnostic)".to_string()
            } else {
                "WARN & ERROR (Default)".to_string()
            },
        }
    }

    /// Updates and persists the diagnostic logging toggle and synchronizes the native menu checkmark.
    pub fn set_diagnostic_enabled(&self, enabled: bool) -> Result<DiagnosticsStatus, String> {
        self.diagnostic_enabled.store(enabled, Ordering::Relaxed);
        save_config(
            &self.config_file,
            &DiagnosticsConfig {
                diagnostic_logging_enabled: enabled,
            },
        )?;

        #[cfg(target_os = "macos")]
        if let Ok(guard) = self.menu_check_item.lock() {
            if let Some(item) = guard.as_ref() {
                let _ = item.set_checked(enabled);
            }
        }

        if enabled {
            self.write_entry(
                "INFO",
                "diagnostics",
                "Diagnostic logging enabled (collecting INFO & DEBUG logs).",
            );
        } else {
            self.write_entry(
                "WARN",
                "diagnostics",
                "Diagnostic logging disabled (returning to WARN & ERROR baseline).",
            );
        }

        Ok(self.status())
    }

    pub fn log_error(&self, target: &str, message: &str) {
        self.write_entry("ERROR", target, message);
    }

    pub fn log_warn(&self, target: &str, message: &str) {
        self.write_entry("WARN", target, message);
    }

    pub fn log_info(&self, target: &str, message: &str) {
        if self.is_diagnostic_enabled() {
            self.write_entry("INFO", target, message);
        }
    }

    #[allow(dead_code)]
    pub fn log_debug(&self, target: &str, message: &str) {
        if self.is_diagnostic_enabled() {
            self.write_entry("DEBUG", target, message);
        }
    }

    /// Opens the platform-standard logs folder in the OS file manager (Finder / Explorer / Files).
    pub fn open_logs_folder(&self) -> Result<(), String> {
        fs::create_dir_all(&self.logs_dir)
            .map_err(|err| format!("Failed to prepare logs directory: {err}"))?;

        #[cfg(target_os = "macos")]
        {
            let status = Command::new("/usr/bin/open")
                .arg(&self.logs_dir)
                .status()
                .map_err(|err| format!("Failed to open logs folder in Finder: {err}"))?;
            if !status.success() {
                return Err(format!("File manager exited with status {status}"));
            }
            Ok(())
        }

        #[cfg(target_os = "windows")]
        {
            native_interaction::platform::open_path_in_default_app(&self.logs_dir)
        }

        #[cfg(all(unix, not(target_os = "macos")))]
        {
            let status = Command::new("xdg-open")
                .arg(&self.logs_dir)
                .status()
                .map_err(|err| format!("Failed to open logs folder: {err}"))?;
            if !status.success() {
                return Err(format!("File manager exited with status {status}"));
            }
            Ok(())
        }
    }

    fn write_entry(&self, level: &str, target: &str, message: &str) {
        let line = format!(
            "{} [{}] [{}] {}\n",
            current_utc_timestamp(),
            level,
            target,
            message
        );

        #[cfg(debug_assertions)]
        eprint!("{line}");

        let _guard = match self.file_lock.lock() {
            Ok(guard) => guard,
            Err(_) => return,
        };

        let _ = fs::create_dir_all(&self.logs_dir);
        let log_path = self.host_log_file();
        rotate_if_needed(&log_path);

        if let Ok(mut file) = OpenOptions::new().create(true).append(true).open(&log_path) {
            let _ = file.write_all(line.as_bytes());
        }
    }
}

fn rotate_if_needed(path: &Path) {
    let Ok(meta) = fs::metadata(path) else {
        return;
    };
    if meta.len() < HOST_LOG_MAX_BYTES {
        return;
    }
    let backup = path.with_extension("log.1");
    if backup.exists() {
        let _ = fs::remove_file(&backup);
    }
    let _ = fs::rename(path, backup);
}

fn load_config(path: &Path) -> DiagnosticsConfig {
    let Ok(raw) = fs::read_to_string(path) else {
        return DiagnosticsConfig::default();
    };
    serde_json::from_str(&raw).unwrap_or_default()
}

fn save_config(path: &Path, config: &DiagnosticsConfig) -> Result<(), String> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)
            .map_err(|err| format!("Failed to create config directory: {err}"))?;
    }
    let payload = serde_json::to_string_pretty(config)
        .map_err(|err| format!("Failed to serialize diagnostics config: {err}"))?;
    fs::write(path, payload).map_err(|err| format!("Failed to persist diagnostics config: {err}"))
}

fn home_dir() -> PathBuf {
    #[cfg(target_os = "windows")]
    {
        if let Ok(local_app_data) = std::env::var("LOCALAPPDATA") {
            return PathBuf::from(local_app_data);
        }
        if let Ok(user_profile) = std::env::var("USERPROFILE") {
            return PathBuf::from(user_profile).join("AppData").join("Local");
        }
    }
    std::env::var("HOME")
        .map(PathBuf::from)
        .unwrap_or_else(|_| std::env::temp_dir())
}

fn default_logs_dir() -> PathBuf {
    #[cfg(target_os = "macos")]
    {
        home_dir()
            .join("Library")
            .join("Logs")
            .join("DesktopAutomationPlatform")
    }
    #[cfg(target_os = "windows")]
    {
        home_dir().join("DesktopAutomationPlatform").join("logs")
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        home_dir()
            .join(".local")
            .join("share")
            .join("desktop-automation-platform")
            .join("logs")
    }
}

fn default_config_file() -> PathBuf {
    #[cfg(target_os = "macos")]
    {
        home_dir()
            .join("Library")
            .join("Application Support")
            .join("DesktopAutomationPlatform")
            .join("diagnostics-config.json")
    }
    #[cfg(target_os = "windows")]
    {
        home_dir()
            .join("DesktopAutomationPlatform")
            .join("diagnostics-config.json")
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        home_dir()
            .join(".local")
            .join("share")
            .join("desktop-automation-platform")
            .join("diagnostics-config.json")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn unique_temp_dir(label: &str) -> PathBuf {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        std::env::temp_dir().join(format!("dap-diag-{label}-{}-{nanos}", std::process::id()))
    }

    #[test]
    fn defaults_to_warn_only_and_persists_toggle() {
        let root = unique_temp_dir("persist");
        let logs_dir = root.join("logs");
        let config_file = root.join("config").join("diagnostics-config.json");

        let service = DiagnosticsService::with_paths(logs_dir.clone(), config_file.clone());
        assert!(!service.is_diagnostic_enabled());
        assert_eq!(
            service.status().effective_level_summary,
            "WARN & ERROR (Default)"
        );

        let updated = service
            .set_diagnostic_enabled(true)
            .expect("should enable diagnostics");
        assert!(updated.diagnostic_logging_enabled);
        assert_eq!(updated.effective_level_summary, "INFO & DEBUG (Diagnostic)");

        // Re-creating the service should reload the persisted preference.
        let reloaded = DiagnosticsService::with_paths(logs_dir, config_file);
        assert!(reloaded.is_diagnostic_enabled());

        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn filters_info_and_debug_logs_unless_diagnostic_mode_enabled() {
        let root = unique_temp_dir("filter");
        let logs_dir = root.join("logs");
        let config_file = root.join("diagnostics-config.json");

        let service = DiagnosticsService::with_paths(logs_dir, config_file);
        service.log_warn("test", "warn-visible");
        service.log_error("test", "error-visible");
        service.log_info("test", "info-hidden");
        service.log_debug("test", "debug-hidden");

        let before = fs::read_to_string(service.host_log_file()).expect("read host log");
        assert!(before.contains("warn-visible"));
        assert!(before.contains("error-visible"));
        assert!(!before.contains("info-hidden"));
        assert!(!before.contains("debug-hidden"));

        service
            .set_diagnostic_enabled(true)
            .expect("enable diagnostics");
        service.log_info("test", "info-visible");
        service.log_debug("test", "debug-visible");

        let after = fs::read_to_string(service.host_log_file()).expect("read host log after");
        assert!(after.contains("info-visible"));
        assert!(after.contains("debug-visible"));

        let _ = fs::remove_dir_all(&root);
    }
}
