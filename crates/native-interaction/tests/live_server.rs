use std::sync::Arc;

use native_interaction::dispatcher::CapabilityDispatcher;
use native_interaction::server::{NativeServerHandle, NATIVE_TOKEN_HEADER};
use serde_json::{json, Value};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

async fn send_http_request(
    port: u16,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<&str>,
) -> (u16, String) {
    let mut stream = TcpStream::connect(("127.0.0.1", port))
        .await
        .expect("connect to loopback Axum server");

    let payload = body.unwrap_or("");
    let mut req =
        format!("{method} {path} HTTP/1.1\r\nHost: 127.0.0.1:{port}\r\nConnection: close\r\n");
    if let Some(tok) = token {
        req.push_str(&format!("{NATIVE_TOKEN_HEADER}: {tok}\r\n"));
    }
    if body.is_some() {
        req.push_str("Content-Type: application/json\r\n");
        req.push_str(&format!("Content-Length: {}\r\n", payload.len()));
    }
    req.push_str("\r\n");
    req.push_str(payload);

    stream.write_all(req.as_bytes()).await.unwrap();
    let mut raw = String::new();
    stream.read_to_string(&mut raw).await.unwrap();

    let (head, body_part) = raw.split_once("\r\n\r\n").unwrap_or((&raw, ""));
    let status_code = head
        .lines()
        .next()
        .and_then(|line| line.split_whitespace().nth(1))
        .and_then(|code| code.parse::<u16>().ok())
        .unwrap_or(0);
    (status_code, body_part.to_string())
}

#[tokio::test]
async fn serves_real_macos_discovery_and_enforces_token_over_loopback_tcp() {
    let dispatcher = Arc::new(CapabilityDispatcher::new_default());
    let mut server = NativeServerHandle::start_loopback(dispatcher)
        .await
        .expect("start loopback Axum server");

    let (unauth_status, _) =
        send_http_request(server.port, "GET", "/native/v1/capabilities", None, None).await;
    assert_eq!(unauth_status, 401);

    let (caps_status, caps_body) = send_http_request(
        server.port,
        "GET",
        "/native/v1/capabilities",
        Some(&server.native_token),
        None,
    )
    .await;
    assert_eq!(caps_status, 200);
    let caps_json: Value = serde_json::from_str(&caps_body).unwrap();
    let caps = caps_json["capabilities"].as_array().unwrap();
    assert_eq!(caps.len(), 29);
    assert!(caps.iter().any(|c| c["id"] == "native.fs.scan@1"));
    assert!(caps.iter().any(|c| c["id"] == "native.fs.extract_text@1"));
    assert!(!caps
        .iter()
        .any(|c| { c["id"].as_str().is_some_and(|id| id.contains("secret")) }));

    let invoke_perms = json!({
        "requestId": "req-live-1",
        "executionId": "exec-live-1",
        "capabilityId": "native.permissions.status@1",
        "arguments": {}
    })
    .to_string();
    let (perms_status, perms_body) = send_http_request(
        server.port,
        "POST",
        "/native/v1/capabilities/invoke",
        Some(&server.native_token),
        Some(&invoke_perms),
    )
    .await;
    assert_eq!(perms_status, 200);
    let perms_json: Value = serde_json::from_str(&perms_body).unwrap();
    assert_eq!(perms_json["status"], "OK");
    assert_eq!(perms_json["result"]["platform"], "macos");

    let invoke_apps = json!({
        "requestId": "req-live-2",
        "executionId": "exec-live-1",
        "capabilityId": "native.app.list@1",
        "arguments": {}
    })
    .to_string();
    let (apps_status, apps_body) = send_http_request(
        server.port,
        "POST",
        "/native/v1/capabilities/invoke",
        Some(&server.native_token),
        Some(&invoke_apps),
    )
    .await;
    assert_eq!(apps_status, 200);
    let apps_json: Value = serde_json::from_str(&apps_body).unwrap();
    assert_eq!(apps_json["status"], "OK");
    assert!(!apps_json["result"]["applications"]
        .as_array()
        .unwrap()
        .is_empty());

    server.shutdown();
}
