use std::path::{Path, PathBuf};
#[cfg(not(target_os = "windows"))]
use std::process::Command;
use std::sync::Arc;

use native_interaction::scope::{canonicalize_allowed_roots, resolve_existing_scoped_path};

use reqwest::Method;
use serde::Serialize;

use crate::state::AppState;

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SuggestedFolder {
    pub label: String,
    pub path: String,
}

#[tauri::command]
pub async fn list_workflows(
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<serde_json::Value, String> {
    state
        .backend
        .relay_request(Method::GET, "/api/v1/workflows", None)
        .await
}

#[tauri::command]
pub async fn get_workflow(
    state: tauri::State<'_, Arc<AppState>>,
    workflow_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&workflow_id, "workflowId")?;
    state
        .backend
        .relay_request(Method::GET, &format!("/api/v1/workflows/{clean_id}"), None)
        .await
}

#[tauri::command]
pub async fn start_execution(
    state: tauri::State<'_, Arc<AppState>>,
    payload: serde_json::Value,
    async_mode: Option<bool>,
) -> Result<serde_json::Value, String> {
    let is_async = async_mode.unwrap_or(true);
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions?async={is_async}"),
            Some(&payload),
        )
        .await
}

#[tauri::command]
pub async fn list_executions(
    state: tauri::State<'_, Arc<AppState>>,
    limit: Option<usize>,
) -> Result<serde_json::Value, String> {
    let safe_limit = limit.unwrap_or(20).clamp(1, 200);
    state
        .backend
        .relay_request(
            Method::GET,
            &format!("/api/v1/executions?limit={safe_limit}"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn get_execution(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    state
        .backend
        .relay_request(Method::GET, &format!("/api/v1/executions/{clean_id}"), None)
        .await
}

#[tauri::command]
pub async fn get_execution_plan(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    state
        .backend
        .relay_request(
            Method::GET,
            &format!("/api/v1/executions/{clean_id}/plan"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn refine_execution_plan(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
    instruction: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    let trimmed = instruction.trim();
    if trimmed.is_empty() {
        return Err("Refinement instruction cannot be empty.".to_string());
    }
    let body = serde_json::json!({ "instruction": trimmed });
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions/{clean_id}/plan/refine"),
            Some(&body),
        )
        .await
}

#[tauri::command]
pub async fn refine_execution_report(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
    instruction: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    let trimmed = instruction.trim();
    if trimmed.is_empty() {
        return Err("Refinement instruction cannot be empty.".to_string());
    }
    let body = serde_json::json!({ "instruction": trimmed });
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions/{clean_id}/report/refine"),
            Some(&body),
        )
        .await
}

#[tauri::command]
pub async fn decide_approval(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
    approval_id: String,
    payload: serde_json::Value,
    async_mode: Option<bool>,
) -> Result<serde_json::Value, String> {
    let clean_exec = validate_path_segment(&execution_id, "executionId")?;
    let clean_appr = validate_path_segment(&approval_id, "approvalId")?;
    let is_async = async_mode.unwrap_or(true);
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions/{clean_exec}/approvals/{clean_appr}?async={is_async}"),
            Some(&payload),
        )
        .await
}

#[tauri::command]
pub async fn pause_execution(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions/{clean_id}/pause"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn resume_execution(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions/{clean_id}/resume"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn cancel_execution(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions/{clean_id}/cancel"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn undo_execution(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/executions/{clean_id}/undo"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn get_execution_events(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
    after_sequence: Option<u64>,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    let seq = after_sequence.unwrap_or(0);
    state
        .backend
        .relay_request(
            Method::GET,
            &format!("/api/v1/executions/{clean_id}/events?afterSequence={seq}"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn get_execution_journal(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
) -> Result<serde_json::Value, String> {
    let clean_id = validate_path_segment(&execution_id, "executionId")?;
    state
        .backend
        .relay_request(
            Method::GET,
            &format!("/api/v1/executions/{clean_id}/journal"),
            None,
        )
        .await
}

/// Returns read-only suggested user folders (`Downloads`, `Desktop`, `Documents`) so users
/// can select common directories cleanly without hardcoding OS paths inside React.
#[tauri::command]
pub async fn get_suggested_folders() -> Result<Vec<SuggestedFolder>, String> {
    #[cfg(target_os = "windows")]
    {
        let known = native_interaction::platform::windows_known_user_folders();
        if !known.is_empty() {
            return Ok(known
                .into_iter()
                .filter(|(_, dir)| dir.is_dir())
                .map(|(label, dir)| SuggestedFolder {
                    label,
                    path: dir.to_string_lossy().to_string(),
                })
                .collect());
        }
    }

    let Some(home) = resolve_home_dir() else {
        return Ok(Vec::new());
    };
    let candidates = ["Downloads", "Desktop", "Documents"];
    let mut folders = Vec::new();
    for label in candidates {
        let dir = home.join(label);
        if dir.is_dir() {
            folders.push(SuggestedFolder {
                label: label.to_string(),
                path: dir.to_string_lossy().to_string(),
            });
        }
    }
    Ok(folders)
}

/// Opens the native OS folder picker dialog and returns the canonicalized UTF-8 directory path,
/// or `Ok(None)` if the user cancelled.
#[tauri::command]
pub async fn pick_directory(initial_path: Option<String>) -> Result<Option<String>, String> {
    let mut dialog = rfd::AsyncFileDialog::new().set_title("Select Folder");
    if let Some(dir) = resolve_initial_directory(initial_path.as_deref()) {
        dialog = dialog.set_directory(dir);
    }

    match dialog.pick_folder().await {
        Some(handle) => canonicalize_selected_path(handle.path()).map(Some),
        None => Ok(None),
    }
}

/// Opens the native OS file picker dialog and returns the canonicalized UTF-8 file path,
/// or `Ok(None)` if the user cancelled.
#[tauri::command]
pub async fn pick_file(initial_path: Option<String>) -> Result<Option<String>, String> {
    let mut dialog = rfd::AsyncFileDialog::new().set_title("Select File");
    if let Some(dir) = resolve_initial_directory(initial_path.as_deref()) {
        dialog = dialog.set_directory(dir);
    }

    match dialog.pick_file().await {
        Some(handle) => canonicalize_selected_path(handle.path()).map(Some),
        None => Ok(None),
    }
}

const BLOCKED_OPEN_EXTENSIONS: &[&str] = &[
    "app", "sh", "bash", "zsh", "command", "dmg", "pkg", "mpkg", "exe", "msi", "bat", "cmd", "ps1",
    "psm1", "psd1", "vbs", "jar", "scpt", "workflow", "action", "tool", "bin", "lnk", "hta", "jse",
    "wsf", "wsh", "scr", "pif", "com", "reg", "msc", "cpl", "msix", "appx", "inf",
];

/// Reveals a verified file inside the OS file manager (Finder / Explorer / Files).
///
/// Security boundary: fetches the execution's approved `scope.allowedPaths` from the local
/// orchestrator and verifies the canonicalized target resides within those roots.
#[tauri::command]
pub async fn reveal_in_file_manager(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
    path: String,
) -> Result<(), String> {
    let target = resolve_execution_scoped_path(&state, &execution_id, &path).await?;
    reveal_path_os(&target)
}

/// Opens a verified non-executable file in the user's default OS viewer.
///
/// Security boundary: enforces execution `scope.allowedPaths` canonicalization, requires a regular
/// file, and rejects executable/script/installer extensions.
#[tauri::command]
pub async fn open_file_in_default_app(
    state: tauri::State<'_, Arc<AppState>>,
    execution_id: String,
    path: String,
) -> Result<(), String> {
    let target = resolve_execution_scoped_path(&state, &execution_id, &path).await?;
    validate_safe_open_target(&target)?;
    open_path_os(&target)
}

async fn resolve_execution_scoped_path(
    state: &Arc<AppState>,
    execution_id: &str,
    path: &str,
) -> Result<PathBuf, String> {
    let clean_id = validate_path_segment(execution_id, "executionId")?;
    let execution = state
        .backend
        .relay_request(Method::GET, &format!("/api/v1/executions/{clean_id}"), None)
        .await?;

    let allowed_paths: Vec<String> = execution
        .get("scope")
        .and_then(|s| s.get("allowedPaths"))
        .and_then(|p| p.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|v| v.as_str().map(str::to_owned))
                .collect()
        })
        .unwrap_or_default();

    let roots = canonicalize_allowed_roots(&allowed_paths).map_err(|err| err.message)?;
    resolve_existing_scoped_path(path, &roots).map_err(|err| err.message)
}

fn validate_safe_open_target(path: &Path) -> Result<(), String> {
    if !path.is_file() {
        return Err("Only regular files may be opened directly.".to_string());
    }
    if let Some(ext) = path.extension().and_then(|e| e.to_str()) {
        let ext_lower = ext.to_ascii_lowercase();
        if BLOCKED_OPEN_EXTENSIONS.contains(&ext_lower.as_str()) {
            return Err(format!(
                "Refusing to directly open potentially executable '.{ext_lower}' file. Use Reveal instead."
            ));
        }
    }
    Ok(())
}

fn reveal_path_os(path: &Path) -> Result<(), String> {
    #[cfg(target_os = "macos")]
    {
        let status = Command::new("open")
            .arg("-R")
            .arg(path)
            .status()
            .map_err(|err| format!("Failed to launch Finder: {err}"))?;
        if !status.success() {
            return Err("Finder failed to reveal the requested file.".to_string());
        }
        Ok(())
    }
    #[cfg(target_os = "windows")]
    {
        native_interaction::platform::reveal_path_in_file_manager(path)
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let parent = path.parent().unwrap_or(path);
        let status = Command::new("xdg-open")
            .arg(parent)
            .status()
            .map_err(|err| format!("Failed to open file manager: {err}"))?;
        if !status.success() {
            return Err("File manager failed to open containing folder.".to_string());
        }
        Ok(())
    }
}

fn open_path_os(path: &Path) -> Result<(), String> {
    #[cfg(target_os = "macos")]
    {
        let status = Command::new("open")
            .arg(path)
            .status()
            .map_err(|err| format!("Failed to open file: {err}"))?;
        if !status.success() {
            return Err("macOS failed to open the requested file.".to_string());
        }
        Ok(())
    }
    #[cfg(target_os = "windows")]
    {
        native_interaction::platform::open_path_in_default_app(path)
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let status = Command::new("xdg-open")
            .arg(path)
            .status()
            .map_err(|err| format!("Failed to open file: {err}"))?;
        if !status.success() {
            return Err("System failed to open the requested file.".to_string());
        }
        Ok(())
    }
}

fn resolve_home_dir() -> Option<PathBuf> {
    std::env::var_os("HOME")
        .or_else(|| std::env::var_os("USERPROFILE"))
        .map(PathBuf::from)
}

fn expand_tilde(raw: &str) -> PathBuf {
    if let Some(home) = resolve_home_dir() {
        if raw == "~" {
            return home;
        }
        if let Some(rest) = raw.strip_prefix("~/").or_else(|| raw.strip_prefix("~\\")) {
            return home.join(rest);
        }
    }
    PathBuf::from(raw)
}

fn resolve_initial_directory(initial_path: Option<&str>) -> Option<PathBuf> {
    let trimmed = initial_path?.trim();
    if trimmed.is_empty() {
        return None;
    }

    let candidate = expand_tilde(trimmed);
    if candidate.is_dir() {
        return Some(candidate);
    }

    candidate
        .parent()
        .filter(|parent| parent.is_dir())
        .map(Path::to_path_buf)
}

fn canonicalize_selected_path(path: &Path) -> Result<String, String> {
    let canonical = native_interaction::scope::normalize_canonical_path(
        std::fs::canonicalize(path)
            .map_err(|err| format!("Selected path could not be resolved: {err}"))?,
    );
    canonical
        .to_str()
        .map(str::to_owned)
        .ok_or_else(|| "Selected path contains non-UTF-8 characters.".to_string())
}

fn validate_path_segment<'a>(raw: &'a str, name: &str) -> Result<&'a str, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty()
        || trimmed.contains('/')
        || trimmed.contains('\\')
        || trimmed.contains("..")
        || trimmed.contains('?')
        || trimmed.contains('#')
    {
        return Err(format!("Invalid {name} segment."));
    }
    Ok(trimmed)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolve_initial_directory_handles_empty_and_missing_paths() {
        assert_eq!(resolve_initial_directory(None), None);
        assert_eq!(resolve_initial_directory(Some("")), None);
        assert_eq!(resolve_initial_directory(Some("   ")), None);
        assert_eq!(
            resolve_initial_directory(Some("/nonexistent-dap-root/sub/leaf")),
            None
        );
    }

    #[test]
    fn resolve_initial_directory_handles_existing_dir_file_and_partial_child() {
        let temp_dir = std::env::temp_dir().join(format!("dap-picker-test-{}", std::process::id()));
        std::fs::create_dir_all(&temp_dir).expect("create temp test dir");
        let file_path = temp_dir.join("sample.txt");
        std::fs::write(&file_path, "test").expect("write temp test file");

        assert_eq!(
            resolve_initial_directory(Some(temp_dir.to_str().unwrap())),
            Some(temp_dir.clone())
        );
        assert_eq!(
            resolve_initial_directory(Some(file_path.to_str().unwrap())),
            Some(temp_dir.clone())
        );
        let missing_child = temp_dir.join("not-created-yet");
        assert_eq!(
            resolve_initial_directory(Some(missing_child.to_str().unwrap())),
            Some(temp_dir.clone())
        );

        let canonical_dir = canonicalize_selected_path(&temp_dir).expect("canonical dir");
        let canonical_file = canonicalize_selected_path(&file_path).expect("canonical file");
        assert!(Path::new(&canonical_dir).is_dir());
        assert!(Path::new(&canonical_file).is_file());
        assert!(canonicalize_selected_path(&missing_child).is_err());

        let _ = std::fs::remove_dir_all(&temp_dir);
    }

    #[test]
    fn safe_open_rejects_executable_and_script_extensions() {
        let temp_dir = std::env::temp_dir().join(format!("dap-open-test-{}", std::process::id()));
        std::fs::create_dir_all(&temp_dir).unwrap();
        let pdf = temp_dir.join("policy.pdf");
        let sh = temp_dir.join("install.sh");
        let dmg = temp_dir.join("setup.dmg");
        let lnk = temp_dir.join("shortcut.lnk");
        let hta = temp_dir.join("payload.hta");
        let ps1 = temp_dir.join("script.ps1");
        let exe = temp_dir.join("setup.exe");
        std::fs::write(&pdf, b"pdf").unwrap();
        std::fs::write(&sh, b"#!/bin/sh").unwrap();
        std::fs::write(&dmg, b"dmg").unwrap();
        std::fs::write(&lnk, b"lnk").unwrap();
        std::fs::write(&hta, b"<script/>").unwrap();
        std::fs::write(&ps1, b"Write-Host hi").unwrap();
        std::fs::write(&exe, b"MZ").unwrap();

        assert!(validate_safe_open_target(&pdf).is_ok());
        assert!(validate_safe_open_target(&sh).is_err());
        assert!(validate_safe_open_target(&dmg).is_err());
        assert!(validate_safe_open_target(&lnk).is_err());
        assert!(validate_safe_open_target(&hta).is_err());
        assert!(validate_safe_open_target(&ps1).is_err());
        assert!(validate_safe_open_target(&exe).is_err());
        assert!(validate_safe_open_target(&temp_dir).is_err());

        let _ = std::fs::remove_dir_all(&temp_dir);
    }
}
