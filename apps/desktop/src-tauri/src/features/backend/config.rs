use std::net::TcpListener;
use std::path::{Path, PathBuf};

use tauri::{AppHandle, Manager};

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
    if let Ok(java_home) = std::env::var("JAVA_HOME") {
        let candidate = PathBuf::from(java_home).join("bin").join("java");
        if candidate.is_file() {
            return candidate;
        }
    }

    let mac_temurin =
        PathBuf::from("/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/java");
    if mac_temurin.is_file() {
        return mac_temurin;
    }

    PathBuf::from("java")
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
        "Could not locate orchestrator JAR in '{}'. Run './scripts/orchestrator.sh build' first or set ORCHESTRATOR_DEV_URL.",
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
}
