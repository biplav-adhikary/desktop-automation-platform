use std::net::TcpListener;
use std::path::{Path, PathBuf};

use tauri::{AppHandle, Manager};

/// Resolved backend launch target: either a GraalVM AOT native binary or a JVM executable JAR.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum OrchestratorLaunchTarget {
    NativeBinary(PathBuf),
    JvmJar { java: PathBuf, jar: PathBuf },
}

/// Allocates a free ephemeral port on loopback (`127.0.0.1`) so multiple launches never collide.
pub fn allocate_loopback_port() -> Result<u16, String> {
    let listener = TcpListener::bind("127.0.0.1:0")
        .map_err(|err| format!("Failed to allocate ephemeral loopback port: {err}"))?;
    let port = listener
        .local_addr()
        .map_err(|err| format!("Failed to inspect allocated port: {err}"))?
        .port();
    Ok(port)
}

/// Generates a 32-byte (64 hex char) cryptographically random session token for `X-Session-Token`.
pub fn generate_session_token() -> Result<String, String> {
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes)
        .map_err(|err| format!("Failed to generate session token: {err}"))?;
    Ok(bytes.iter().map(|b| format!("{b:02x}")).collect())
}

/// Validates an external `ORCHESTRATOR_DEV_URL` override, restricting it strictly to loopback HTTP.
pub fn validate_loopback_dev_url(raw: &str) -> Result<(String, u16), String> {
    let parsed = reqwest::Url::parse(raw.trim())
        .map_err(|err| format!("Invalid ORCHESTRATOR_DEV_URL '{raw}': {err}"))?;

    if parsed.scheme() != "http" {
        return Err(format!(
            "ORCHESTRATOR_DEV_URL must use http:// on loopback, got '{}'",
            parsed.scheme()
        ));
    }

    let host = parsed.host_str().unwrap_or_default();
    if host != "127.0.0.1" && host != "localhost" && host != "::1" {
        return Err(format!(
            "ORCHESTRATOR_DEV_URL must target a loopback host, got '{host}'"
        ));
    }

    let port = parsed
        .port_or_known_default()
        .ok_or_else(|| "ORCHESTRATOR_DEV_URL is missing a port".to_string())?;
    let normalized = format!("http://{host}:{port}");
    Ok((normalized, port))
}

/// Resolves the `java` executable from `JAVA_HOME`, standard macOS Temurin path, or `PATH`.
pub fn resolve_java_binary() -> PathBuf {
    let java_bin = if cfg!(windows) { "java.exe" } else { "java" };
    if let Ok(java_home) = std::env::var("JAVA_HOME") {
        let candidate = PathBuf::from(java_home).join("bin").join(java_bin);
        if candidate.is_file() {
            return candidate;
        }
    }

    #[cfg(target_os = "macos")]
    {
        let mac_temurin = PathBuf::from(
            "/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/java",
        );
        if mac_temurin.is_file() {
            return mac_temurin;
        }
    }

    PathBuf::from(java_bin)
}

/// Resolves the orchestrator launch target, preferring a compiled native binary unless JVM mode
/// is explicitly requested via `ORCHESTRATOR_PREFER_JVM=1` or `ORCHESTRATOR_JAR_PATH`.
pub fn resolve_orchestrator_launch_target(
    app: &AppHandle,
) -> Result<OrchestratorLaunchTarget, String> {
    if let Ok(explicit_bin) = std::env::var("ORCHESTRATOR_BIN_PATH") {
        let path = PathBuf::from(&explicit_bin);
        if is_executable_file(&path) {
            return Ok(OrchestratorLaunchTarget::NativeBinary(path));
        }
        return Err(format!(
            "ORCHESTRATOR_BIN_PATH does not point to an executable binary: {}",
            path.display()
        ));
    }

    let prefer_jvm = is_truthy_env("ORCHESTRATOR_PREFER_JVM")
        || std::env::var("ORCHESTRATOR_JAR_PATH")
            .map(|v| !v.trim().is_empty())
            .unwrap_or(false);

    if !prefer_jvm {
        let resource_dir = app.path().resource_dir().ok();
        let manifest_dir = Path::new(env!("CARGO_MANIFEST_DIR"));
        let dev_target_dir = manifest_dir.join("../../../services/orchestrator/target");
        if let Some(bin) = find_native_binary(resource_dir.as_deref(), &dev_target_dir) {
            return Ok(OrchestratorLaunchTarget::NativeBinary(bin));
        }
    }

    let jar = resolve_orchestrator_jar(app)?;
    let java = resolve_java_binary();
    Ok(OrchestratorLaunchTarget::JvmJar { java, jar })
}

fn native_binary_filename() -> &'static str {
    if cfg!(windows) {
        "orchestrator.exe"
    } else {
        "orchestrator"
    }
}

fn find_native_binary(resource_dir: Option<&Path>, dev_target_dir: &Path) -> Option<PathBuf> {
    let bin_name = native_binary_filename();
    if let Some(dir) = resource_dir {
        let bundled = dir.join(bin_name);
        if is_executable_file(&bundled) {
            return Some(bundled);
        }
    }

    let dev_bin = dev_target_dir.join(bin_name);
    if is_executable_file(&dev_bin) {
        // Avoid silently launching a stale dev native binary after rebuilding the JVM JAR.
        if let Some(dev_jar) = find_executable_jar_in(dev_target_dir) {
            let bin_mtime = std::fs::metadata(&dev_bin).and_then(|m| m.modified()).ok();
            let jar_mtime = std::fs::metadata(&dev_jar).and_then(|m| m.modified()).ok();
            if let (Some(bm), Some(jm)) = (bin_mtime, jar_mtime) {
                if jm > bm {
                    return None;
                }
            }
        }
        return Some(dev_bin);
    }

    None
}

fn is_executable_file(path: &Path) -> bool {
    let Ok(meta) = std::fs::metadata(path) else {
        return false;
    };
    if !meta.is_file() {
        return false;
    }
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        meta.permissions().mode() & 0o111 != 0
    }
    #[cfg(not(unix))]
    {
        true
    }
}

fn is_truthy_env(name: &str) -> bool {
    std::env::var(name)
        .map(|val| {
            let normalized = val.trim().to_ascii_lowercase();
            normalized == "1" || normalized == "true" || normalized == "yes"
        })
        .unwrap_or(false)
}

/// Resolves the `workflows/` directory containing first-party `workflow.json` packages:
/// 1. Explicit `ORCHESTRATOR_WORKFLOWS_DIR` environment override
/// 2. Bundled app resources (`<resource_dir>/workflows` inside `.app/Contents/Resources`)
/// 3. Repository root `workflows/` during local development
pub fn resolve_workflows_dir(app: &AppHandle) -> Option<PathBuf> {
    if let Ok(explicit) = std::env::var("ORCHESTRATOR_WORKFLOWS_DIR") {
        let trimmed = explicit.trim();
        if !trimmed.is_empty() {
            let path = PathBuf::from(trimmed);
            if path.is_dir() {
                return Some(path);
            }
        }
    }

    let resource_dir = app.path().resource_dir().ok();
    let manifest_dir = Path::new(env!("CARGO_MANIFEST_DIR"));
    let dev_workflows_dir = manifest_dir.join("../../../workflows");
    find_workflows_dir(resource_dir.as_deref(), &dev_workflows_dir)
}

fn find_workflows_dir(resource_dir: Option<&Path>, dev_workflows_dir: &Path) -> Option<PathBuf> {
    if let Some(dir) = resource_dir {
        let bundled = dir.join("workflows");
        if bundled.is_dir() {
            return Some(bundled);
        }
    }
    if dev_workflows_dir.is_dir() {
        return Some(dev_workflows_dir.to_path_buf());
    }
    None
}

/// Locates the Spring Boot executable JAR from explicit env override, Tauri bundle resources,
/// or the local Maven `target/` directory during development.
pub fn resolve_orchestrator_jar(app: &AppHandle) -> Result<PathBuf, String> {
    if let Ok(explicit) = std::env::var("ORCHESTRATOR_JAR_PATH") {
        let path = PathBuf::from(&explicit);
        if path.is_file() {
            return Ok(path);
        }
        return Err(format!(
            "ORCHESTRATOR_JAR_PATH does not point to an existing JAR: {}",
            path.display()
        ));
    }

    if let Ok(resource_dir) = app.path().resource_dir() {
        let bundled = resource_dir.join("orchestrator.jar");
        if bundled.is_file() {
            return Ok(bundled);
        }
    }

    let manifest_dir = Path::new(env!("CARGO_MANIFEST_DIR"));
    let target_dir = manifest_dir.join("../../../services/orchestrator/target");
    if let Some(jar) = find_executable_jar_in(&target_dir) {
        return Ok(jar);
    }

    Err(format!(
        "Could not locate orchestrator JAR in '{}'. Run 'pnpm build:orchestrator' first or set ORCHESTRATOR_DEV_URL.",
        target_dir.display()
    ))
}

fn find_executable_jar_in(dir: &Path) -> Option<PathBuf> {
    let entries = std::fs::read_dir(dir).ok()?;
    for entry in entries.flatten() {
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        let name = path.file_name()?.to_str()?;
        if name.starts_with("orchestrator-")
            && name.ends_with(".jar")
            && !name.ends_with(".jar.original")
        {
            return Some(path);
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn allocates_non_zero_loopback_port() {
        let port = allocate_loopback_port().expect("should allocate port");
        assert!(port > 0);
    }

    #[test]
    fn generates_distinct_64_char_hex_tokens() {
        let first = generate_session_token().expect("token 1");
        let second = generate_session_token().expect("token 2");
        assert_eq!(first.len(), 64);
        assert_eq!(second.len(), 64);
        assert_ne!(first, second);
        assert!(first.chars().all(|c| c.is_ascii_hexdigit()));
    }

    #[test]
    fn accepts_loopback_dev_url_and_rejects_external_host() {
        let (url, port) =
            validate_loopback_dev_url("http://127.0.0.1:18080/").expect("loopback should pass");
        assert_eq!(url, "http://127.0.0.1:18080");
        assert_eq!(port, 18080);

        assert!(validate_loopback_dev_url("http://0.0.0.0:8080").is_err());
        assert!(validate_loopback_dev_url("http://example.com:8080").is_err());
        assert!(validate_loopback_dev_url("https://127.0.0.1:8080").is_err());
    }

    #[test]
    fn prefers_bundled_native_binary_over_dev_target_and_ignores_non_executable() {
        let temp_root =
            std::env::temp_dir().join(format!("dap-backend-config-test-{}", std::process::id()));
        let resource_dir = temp_root.join("resources");
        let dev_dir = temp_root.join("target");
        std::fs::create_dir_all(&resource_dir).expect("create resource_dir");
        std::fs::create_dir_all(&dev_dir).expect("create dev_dir");

        let dev_bin = dev_dir.join(native_binary_filename());
        std::fs::write(&dev_bin, b"#!/bin/sh\n").expect("write dev bin");

        // Non-executable file on unix should not be selected.
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(&dev_bin, std::fs::Permissions::from_mode(0o644))
                .expect("chmod 644");
            assert_eq!(find_native_binary(Some(&resource_dir), &dev_dir), None);

            std::fs::set_permissions(&dev_bin, std::fs::Permissions::from_mode(0o755))
                .expect("chmod 755");
        }

        assert_eq!(
            find_native_binary(Some(&resource_dir), &dev_dir),
            Some(dev_bin.clone())
        );

        let bundled_bin = resource_dir.join(native_binary_filename());
        std::fs::write(&bundled_bin, b"#!/bin/sh\n").expect("write bundled bin");
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(&bundled_bin, std::fs::Permissions::from_mode(0o755))
                .expect("chmod 755");
        }

        assert_eq!(
            find_native_binary(Some(&resource_dir), &dev_dir),
            Some(bundled_bin)
        );

        let _ = std::fs::remove_dir_all(&temp_root);
    }

    #[test]
    fn prefers_bundled_workflows_dir_over_dev_root() {
        let temp_root =
            std::env::temp_dir().join(format!("dap-backend-workflows-test-{}", std::process::id()));
        let resource_dir = temp_root.join("resources");
        let dev_workflows = temp_root.join("dev-workflows");
        std::fs::create_dir_all(&resource_dir).expect("create resource_dir");
        std::fs::create_dir_all(&dev_workflows).expect("create dev_workflows");

        assert_eq!(
            find_workflows_dir(Some(&resource_dir), &dev_workflows),
            Some(dev_workflows.clone())
        );

        let bundled_workflows = resource_dir.join("workflows");
        std::fs::create_dir_all(&bundled_workflows).expect("create bundled_workflows");
        assert_eq!(
            find_workflows_dir(Some(&resource_dir), &dev_workflows),
            Some(bundled_workflows)
        );

        let _ = std::fs::remove_dir_all(&temp_root);
    }
}
