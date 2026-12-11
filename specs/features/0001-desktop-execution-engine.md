# Feature Specification: Desktop Execution Engine

- **Spec ID:** `0001`
- **Status:** `In Progress` (Core engine, Axum server, macOS adapters, Java client/strategy/policy/verifier, and UI readiness implemented; manual macOS GUI/permission validation pending)
- **Milestone:** `Milestone 2` (Foundation for Milestones 3–6)
- **Related Docs:** [AGENTS.md](../../AGENTS.md), [product-vision.md](../../docs/product-vision.md), [high-level-architecture.md](../../docs/high-level-architecture.md)
- **Related ADRs:** [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md)

---

## 1. Objective & Context

Enable the platform to execute desktop and operating-system tasks reliably and safely through a **Desktop Execution Engine** built around three complementary execution strategies:

1. **Headless / Background Execution** — operate without interacting with the visible desktop.
2. **Accessibility-Based Execution** — inspect and operate GUI applications semantically via OS accessibility trees without taking over the user's physical mouse or keyboard.
3. **Visual / Interactive Execution** — capture screenshots for visual interpretation and fall back to mouse/keyboard input under exclusive desktop control when headless and accessibility routes are insufficient.

This specification establishes the strict responsibility split between **Java / Spring Boot (Orchestration Layer)** and **Rust (Native Execution Layer)**, the authenticated **Loopback HTTP/JSON IPC** contract between them, platform-neutral Rust traits with a **macOS-first adapter**, **exclusive desktop control locking**, and **verification/acceptance criteria**.

---

## 2. Scope & Explicit Non-Goals

### In Scope
- Strict component boundary: **only the Rust backend interacts with the operating system**; Java orchestrates via defined IPC / capability contracts.
- Reusable Rust library crate `crates/native-interaction` hosted via an **Axum** loopback HTTP/JSON server inside `apps/desktop/src-tauri`.
- Platform-neutral execution contracts supporting all three execution strategies (`HEADLESS`, `ACCESSIBILITY`, `VISUAL`) and independent observation (`screen.capture`).
- Strategy metadata and selection rules in the Java Orchestration Layer (preferring least intrusive and most reliable execution).
- macOS platform adapter covering:
  - OS permission diagnostics (`Accessibility`, `Screen Recording`).
  - Application and window discovery (`NSWorkspace`, `CGWindowListCopyWindowInfo`).
  - Accessibility tree inspection and semantic actions (`AXUIElement`).
  - Independent bounded screenshot capture (`ScreenCaptureKit` / `CGWindow` / display capture).
  - Mouse and keyboard synthesis (`CGEvent`) gated by an exclusive desktop control lock.
  - Scoped headless OS primitives (user-approved filesystem operations and safe process/file reveal primitives).
- Lease-based exclusive desktop control lock (`acquire`, `heartbeat`, `release`, user interruption detection).
- Controlled macOS test fixture window/app + validation across at least two unrelated macOS applications.

### Out of Scope / Non-Goals
- Windows (`UI Automation`, `SendInput`) and Linux (`AT-SPI`) implementations (only platform-neutral abstractions are required initially; Windows support is a planned follow-up).
- LangChain4j agent loop, LLM provider integrations, or vision model prompting (owned by Java orchestration in Milestone 3+/4; this spec defines the native observation/action contracts they call).
- Full Playwright browser-driver integration internals (modeled as a Headless capability slot in the registry, implemented in its dedicated workflow/capability milestone).
- Third-party untrusted native plugins or arbitrary shell-execution capabilities.
- Continuous background screen recording, keylogging, or unverified blind coordinate scripting.

---

## 3. Architecture Boundaries & Component Ownership

Per `AGENTS.md` §3–§6, responsibilities are strictly partitioned:

| Component | Responsibilities | Explicit Prohibitions |
| --- | --- | --- |
| **Java / Spring Boot**<br>*(Orchestration Layer)* | • Workflow execution & agent reasoning<br>• LangChain4j & LLM integration (including visual interpretation of screenshots)<br>• Capability discovery & execution strategy selection<br>• Task state & durable execution lifecycle<br>• Policy & user permission validation<br>• Retry, recovery, and post-action verification logic<br>• Structured execution event emission | • Must **not** call OS, Accessibility, Window, Screen Capture, or Mouse/Keyboard APIs directly<br>• Must **not** bypass capability contracts for unmanaged system side effects |
| **Rust**<br>*(Native Execution Layer)* | • All operating-system interaction<br>• Window & application discovery<br>• macOS Accessibility (`AXUIElement`) inspection & semantic actions<br>• Screenshot capture (independent observation and visual execution)<br>• Mouse & keyboard control<br>• Desktop OS permission checks & **exclusive control locking**<br>• Platform-specific adapters (`macos/` isolated behind traits)<br>• Native process & lifecycle management | • Must **not** contain LLM calls, LangChain4j, or agent planning<br>• Must **not** own workflow state machines or policy definitions<br>• Must **not** expose the native HTTP server or privileged OS actions to React/Tauri commands |
| **Desktop UI**<br>*(React + Tauri WebView)* | • Permission onboarding & recovery prompts<br>• Execution progress, control-lock active indicator, and pause/cancel controls<br>• User approval prompts | • Must **not** invoke native click, type, screenshot, or filesystem capabilities directly |

```mermaid
flowchart TB
    subgraph UI["Desktop UI (React / TypeScript)"]
        Status["Execution Status, Control Indicator & Approvals"]
    end

    subgraph Java["Java / Spring Boot (Orchestration Layer)"]
        Engine["Workflow Runtime & Agent (LangChain4j)"]
        Selector["Strategy Selector<br/>(Headless -> Accessibility -> Visual)"]
        Policy["Policy & Permission Gate"]
        Verify["Retry, Recovery & Verification"]
        Engine --> Selector --> Policy --> Verify
    end

    subgraph IPC["Authenticated Loopback HTTP/JSON (127.0.0.1:<ephemeral> + X-Native-Token)"]
        Contract["Defined Capability Contracts"]
    end

    subgraph Rust["Rust Native Execution Layer (crates/native-interaction hosted in src-tauri)"]
        Auth["Token Auth & Scope Guard"]
        Lock["Exclusive Control Lock Manager"]
        Traits["PlatformAdapter Traits"]
        Headless["Headless OS Adapter<br/>(Scoped FS / App Launch)"]
        AX["Accessibility Adapter<br/>(NSWorkspace / CGWindow / AX)"]
        Vis["Visual & Screen Capture Adapter<br/>(Screenshot / CGEvent Input)"]
        Auth --> Traits
        Lock --> Vis
        Traits --> Headless
        Traits --> AX
        Traits --> Vis
    end

    UI <-->|"Tauri IPC (Status / Approvals / Cancel only)"| Java
    Verify <-->|"HTTP POST /native/v1/..."| Contract
    Contract <-->|"Axum Router (Never exposed to UI)"| Auth
```

---

## 4. Core Execution Strategies & Strategy Selection

### 4.1 Execution Strategies

1. **Headless / Background Execution (`HEADLESS`)**
   - Operates without touching the visible desktop or changing window focus.
   - Examples: scoped filesystem reads/moves/hashing, structured document parsing/generation, local/remote APIs, headless Playwright browser automation.
   - System/OS-level primitives execute via Rust capability contracts; pure in-memory data/document transformations or external HTTP/Playwright adapters remain behind explicit capability contracts.

2. **Accessibility-Based Execution (`ACCESSIBILITY`)**
   - Inspects and operates desktop applications semantically via OS accessibility APIs.
   - Discovers running apps and windows, inspects bounded accessibility trees, locates controls by semantic selectors, triggers actions (`press`, `set_value`, `select`, `scroll`), and reads element states.
   - Does **not** take over the user's physical mouse or keyboard (unless a specific AX action unavoidably alters focus, in which case focus changes are reported in `ActionOutcome`).

3. **Visual / Interactive Execution (`VISUAL`)**
   - Uses screenshot observations (interpreted by Java/LLM vision) together with synthetic mouse and keyboard input (`click`, `double_click`, `type_text`, `hotkey`, `scroll`, `drag`) when headless and accessibility routes are unavailable or unreliable.
   - Requires an **active exclusive desktop control lock**, user notification in the UI, OS permissions (`Screen Recording` + `Accessibility`), and post-action verification via fresh observation.

4. **Independent Observation (`OBSERVATION`)**
   - Screen capture (`native.screen.capture@1`) and window/AX inspection (`native.window.list@1`, `native.ax.inspect@1`) must work as **independent read-only observation capabilities** without requiring an exclusive desktop control lock.

### 4.2 Strategy Selection Policy (Java Orchestrator)

Workflows declare **required capabilities and interaction constraints** (e.g., allowed strategies, forbidden interactive control, target app/path scope), never hardcoded OS mechanisms.

For any goal step, the Java **Strategy Selector** evaluates candidates in strict preference order:

1. **Headless / Background** — select if a headless capability satisfies the step within declared permissions and constraints.
2. **Accessibility-Based** — select if headless is unavailable/insufficient, target exposes a usable accessibility tree, and OS Accessibility permission is granted.
3. **Visual / Interactive** — select only as a fallback when both Headless and Accessibility cannot reliably perform the operation, the workflow/user policy allows interactive control, required OS permissions are granted, and an exclusive control lock can be acquired.

If no eligible strategy passes policy and permission checks, execution transitions to `awaiting-permission` or `awaiting-approval` (or fails closed with a structured denial).

---

## 5. Defined IPC & Native Capability Contracts (Java ↔ Rust)

### 5.1 Transport & Startup Security Design

1. **Exclusive loopback binding:** The Rust Axum capability server binds strictly to `127.0.0.1:0` (OS-assigned ephemeral port), never `0.0.0.0`.
2. **Per-launch secret:** At startup, Rust generates a 32-byte cryptographically random hex token (`ORCHESTRATOR_NATIVE_TOKEN`).
3. **Private env handoff:** When Rust spawns the Spring Boot orchestrator (per [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md)), it passes `ORCHESTRATOR_NATIVE_URL=http://127.0.0.1:<port>` and `ORCHESTRATOR_NATIVE_TOKEN=<token>` strictly via **process environment variables** — never CLI arguments.
4. **Mandatory request authentication:** Every `/native/v1/**` endpoint requires `X-Native-Token`, validated using constant-time comparison (`subtle` / constant-time byte compare). Requests missing or failing token validation return `401 Unauthorized` without invoking any adapter.
5. **Origin & UI isolation:** Requests carrying an unexpected `Origin` header are rejected (`403 Forbidden`), and **no Tauri `#[tauri::command]` or React client may proxy or expose `/native/v1/**` endpoints**.

### 5.2 Standard Request / Response Envelope

All capability endpoints accept and return explicit versioned JSON DTOs:

```json
// Request envelope: POST /native/v1/capabilities/invoke
{
  "requestId": "req_01J...",
  "executionId": "exec_01J...",
  "capabilityId": "native.ax.press@1",
  "leaseId": null,
  "timeoutMs": 5000,
  "scope": {
    "allowedAppBundleIds": ["com.apple.TextEdit"],
    "allowedPaths": []
  },
  "arguments": {
    "elementRef": "el_...",
    "selector": { "role": "AXButton", "title": "Save", "timeoutMs": 2000 }
  }
}
```

```json
// Success response envelope
{
  "requestId": "req_01J...",
  "status": "OK",
  "strategy": "ACCESSIBILITY",
  "durationMs": 42,
  "untrustedData": true,
  "result": { "...": "..." },
  "evidence": {
    "focusedWindowId": "win_104",
    "postActionObservation": { "...": "..." }
  }
}
```

```json
// Failure response envelope
{
  "requestId": "req_01J...",
  "status": "ERROR",
  "durationMs": 15,
  "error": {
    "code": "ELEMENT_NOT_FOUND",
    "message": "No accessible element matched role=AXButton title='Save' within 2000ms.",
    "retryable": true,
    "recoveryHint": null
  }
}
```

### 5.3 Capability Registry Contract (`@1`)

| Capability ID | Strategy | Lock Required | Effect Class | Summary & Key Arguments / Result |
| --- | --- | --- | --- | --- |
| `native.permissions.status@1` | `OBSERVATION` | No | `READ` | Returns `accessibilityGranted`, `screenRecordingGranted`, and macOS Settings recovery URIs. |
| `native.app.list@1` | `OBSERVATION` | No | `READ` | Lists running user applications (`pid`, `bundleId`, `name`, `isActive`, `isHidden`). |
| `native.window.list@1` | `OBSERVATION` | No | `READ` | Lists visible/on-screen windows (`windowId`, `pid`, `bundleId`, `title`, `bounds`, `isFocused`, `isMinimized`). |
| `native.window.focused@1` | `OBSERVATION` | No | `READ` | Returns active application and focused window metadata. |
| `native.ax.inspect@1` | `ACCESSIBILITY` | No | `READ` | Returns bounded accessibility tree (`maxDepth` default `4`, hard cap `12`; `maxNodes` default `250`, hard cap `1000`) with session-scoped `elementRef` and structural fingerprint. |
| `native.ax.find@1` | `ACCESSIBILITY` | No | `READ` | Searches elements within a window/app by `ElementSelector` (`role`, `subrole`, `title`, `label`, `identifier`, `valueContains`, `index`, `timeoutMs`). |
| `native.screen.capture@1` | `OBSERVATION` | No | `READ` | Captures bounded PNG/WebP screenshot for `windowId`, `displayId`, or `bounds` (`Rect`); returns artifact path/bytes reference, dimensions, scale factor, and redaction flags. |
| `native.window.focus@1` | `ACCESSIBILITY` | No | `ACT` | Brings target `windowId`/`pid` to foreground and verifies focus change. |
| `native.ax.press@1` | `ACCESSIBILITY` | No | `ACT` | Invokes `AXPress` on target `elementRef` (falling back to selector re-resolution if stale). |
| `native.ax.set_value@1` | `ACCESSIBILITY` | No | `WRITE` | Sets text/value on target editable AX element (`AXValue`) and reads back observed value. Rejects `AXSecureTextField`. |
| `native.ax.select@1` | `ACCESSIBILITY` | No | `ACT` | Selects menu item, combo option, tab, or checkbox/radio state. |
| `native.ax.scroll@1` | `ACCESSIBILITY` | No | `ACT` | Scrolls an accessible scroll area or container by direction/amount. |
| `native.control_lock.acquire@1` | `VISUAL` | N/A | `CONTROL` | Acquires exclusive desktop control lease (`executionId`, `reason`, `ttlMs`); fails with `CONTROL_LOCK_CONTENDED` if held by another execution. |
| `native.control_lock.heartbeat@1` | `VISUAL` | Yes | `CONTROL` | Renews active lease before TTL expiry; fails with `CONTROL_LOCK_INTERRUPTED` if user intervened. |
| `native.control_lock.release@1` | `VISUAL` | Yes | `CONTROL` | Releases active lease immediately. |
| `native.control_lock.status@1` | `OBSERVATION` | No | `READ` | Reports current lock state (`unlocked` \| `locked`, owner `executionId`, `expiresAt`, `interrupted`). |
| `native.input.click@1` | `VISUAL` | **Yes** | `ACT` | Performs mouse move/click/double-click/right-click at bounded screen or window-relative coordinates. |
| `native.input.type@1` | `VISUAL` | **Yes** | `WRITE` | Types text or key sequence into currently focused window. |
| `native.input.hotkey@1` | `VISUAL` | **Yes** | `ACT` | Sends bounded key chord (e.g., `Cmd+S`); blocks OS lock-screen/system-destructive chords unless explicitly allowlisted. |
| `native.input.scroll@1` | `VISUAL` | **Yes** | `ACT` | Sends wheel scroll events at target coordinates. |
| `native.fs.list@1` | `HEADLESS` | No | `READ` | Lists directory entries strictly within `scope.allowedPaths` (canonicalized, symlink-escape checked). |
| `native.fs.read_meta@1` | `HEADLESS` | No | `READ` | Reads file size, timestamps, MIME/extension, and SHA-256 hash within `scope.allowedPaths`. |
| `native.fs.move@1` | `HEADLESS` | No | `WRITE` | Moves/renames file between canonical paths inside `scope.allowedPaths` without overwrite unless explicit. |

> **Design Note:** `native.fs.*` capabilities satisfy the rule that only Rust interacts directly with the OS filesystem for workflow actions, while Java orchestrates planning, rule evaluation, and journaling.

---

## 6. Exclusive Desktop Control Locking & Interruption Semantics

Visual/interactive execution (`native.input.*`) manipulates the user's physical pointer and keyboard, so it is treated as a strict permission and safety boundary:

1. **Explicit Lease Acquisition:** Java must validate workflow + user permission for `VISUAL_CONTROL`, emit an execution event notifying the UI, and call `native.control_lock.acquire@1` before issuing any `native.input.*` call.
2. **Fail-Closed Enforcement in Rust:** Every `native.input.*` handler verifies `leaseId` matches the active, non-expired, non-interrupted lease in `ControlLockManager`. Missing, expired, or mismatched leases return `CONTROL_LOCK_REQUIRED` or `CONTROL_LOCK_INTERRUPTED`.
3. **Bounded Lease TTL & Auto-Release:** Leases have a finite TTL (default `15_000 ms`, max `60_000 ms`) requiring heartbeat renewal; if Java crashes or disconnects, Rust automatically releases the lock on TTL expiry or child-process exit.
4. **User Interruption & Emergency Stop:**
   - Rust monitors for explicit user cancellation (via Tauri UI Stop/Pause button or configured emergency-abort shortcut) and unexpected large physical mouse movement/input interference during a lease.
   - On interruption, Rust marks the lease `interrupted`, stops injecting input immediately, and returns `CONTROL_LOCK_INTERRUPTED` so Java transitions the execution to `paused` or `cancelled`.
5. **Independent Observation Exception:** `native.screen.capture@1` and `native.ax.inspect@1` do **not** require the control lock and may run even when interactive control is denied or locked.

---

## 7. Rust Crate Structure & Cross-Platform Adapter Design

Create workspace member `crates/native-interaction` (referenced by `apps/desktop/src-tauri/Cargo.toml`):

```text
crates/native-interaction/
├── Cargo.toml
├── README.md
└── src/
    ├── lib.rs                  # Public crate exports
    ├── contract.rs             # Versioned request/response DTOs & failure taxonomy
    ├── catalog.rs              # Static capability registry & strategy mappings
    ├── lock.rs                 # Lease-based ControlLockManager
    ├── scope.rs                # App/window/path canonicalization & safety guards
    ├── server.rs               # Axum router (127.0.0.1, X-Native-Token middleware)
    ├── dispatcher/             # Feature-split capability handlers + timeout enforcement
    │   ├── mod.rs
    │   ├── element_cache.rs
    │   ├── observation.rs
    │   ├── accessibility.rs
    │   ├── visual.rs
    │   └── filesystem.rs
    └── platform/
        ├── mod.rs              # PlatformAdapter trait + OS selection (#[cfg])
        ├── common/             # Shared OS-neutral filesystem & selector helpers
        ├── mock.rs             # In-memory mock adapter for cross-platform unit tests
        └── macos/              # Isolated macOS FFI adapters (permissions, windows, ax, capture, input, fs)
```

### Key Rust Design Rules (`AGENTS.md` §4–§5)
- All `unsafe` FFI (`AXUIElementRef`, `CFTypeRef`, `CGEventRef`) must stay strictly inside `crates/native-interaction/src/platform/macos/`, wrapped in RAII types that call `CFRelease` on `Drop`, with safety comments explaining invariants.
- `ElementRef` handles are opaque IDs mapped inside an in-memory session cache with TTL/max-entries and paired with structural fingerprints (`pid`, `windowId`, `role`, `title`, `pathIndices`) so stale UI handles trigger clean re-resolution or `ELEMENT_NOT_FOUND` rather than operating on the wrong control.
- Future Windows (`platform/windows/`) and Linux (`platform/linux/`) modules implement the same `PlatformAdapter` trait without changing Java contracts.

---

## 8. Security, Permissions & Trust Boundaries

1. **Untrusted Content (`AGENTS.md` Invariant #7):**
   - Window titles, AX labels/values, and screenshot contents come from untrusted external apps.
   - Rust truncates oversized text values (e.g., max `4 KiB` per node value, max `1000` nodes per inspect response) and tags observation responses with `"untrustedData": true`.
   - Java wraps external observations as untrusted data before passing them to any LLM prompt.
2. **Restricted Targets & Credential Protection:**
   - Rust rejects actions targeting `AXSecureTextField` (password inputs), macOS SecurityAgent / Keychain password dialogs, or the platform's own Tauri window (`self-pid`) with `UNSAFE_TARGET_REJECTED`.
   - Never log `value` payloads written by `set_value` / `input.type` or raw screenshot bytes in standard application logs.
3. **Path Scope Enforcement (`HEADLESS`):**
   - `native.fs.*` canonicalizes paths (`std::fs::canonicalize` / parent canonicalization for destinations), rejects `..` traversal and symlink escapes outside `scope.allowedPaths`, and refuses root/home-wide wildcards.
4. **Defense-in-Depth Permission Checks:**
   - Java validates workflow capability declarations and user grants before invoking `/native/v1/capabilities/invoke`.
   - Rust validates OS permissions (`Accessibility`, `Screen Recording`), `scope` constraints, and `ControlLock` state at execution time.

---

## 9. Reliability, Verification & Failure Handling

### 9.1 Failure Taxonomy

| Error Code | Retryable | Trigger |
| --- | --- | --- |
| `UNAUTHORIZED` | No | Missing or invalid `X-Native-Token` |
| `PERMISSION_DENIED` | No (recoverable after grant) | Missing macOS Accessibility / Screen Recording permission |
| `CONTROL_LOCK_REQUIRED` | No | `native.input.*` called without valid `leaseId` |
| `CONTROL_LOCK_CONTENDED` | Yes (bounded) | Another execution holds active desktop control lock |
| `CONTROL_LOCK_INTERRUPTED` | No | User interrupted or cancelled active control lease |
| `TARGET_APP_NOT_RUNNING` | No | Target PID/bundle not running |
| `WINDOW_NOT_FOUND` | Yes (bounded) | Target window missing or closed |
| `ELEMENT_NOT_FOUND` | Yes (bounded) | Selector matched 0 elements within timeout |
| `AMBIGUOUS_SELECTOR` | No | Selector matched >1 element when unique match required |
| `ACTION_NOT_SUPPORTED` | No | Control lacks requested AX action/attribute |
| `UNSAFE_TARGET_REJECTED` | No | Password field, security prompt, or out-of-scope path/app |
| `TIMEOUT` | Yes (bounded) | Native operation exceeded `timeoutMs` |

### 9.2 Verification Responsibility (`AGENTS.md` Invariant #12 & #16)
- Rust executes the requested primitive and returns **observable post-action evidence** (e.g., read-back `AXValue` after `set_value`, active window ID after `window.focus`).
- Java owns **semantic verification and retry policy**: it evaluates whether the expected outcome occurred (using returned evidence or a follow-up `native.ax.find` / `native.screen.capture` observation) and triggers bounded retries or fallback strategy transitions only when safe and idempotent.

---

## 10. Phased Delivery Plan

To keep implementation incremental and testable:

- **Phase 2A — Core IPC, Discovery, Accessibility & Independent Capture:**
  - Scaffold `crates/native-interaction` + Axum server hosted in `apps/desktop/src-tauri` + Java `NativeCapabilityClient`.
  - Implement `native.permissions.status@1`, `native.app.list@1`, `native.window.*@1`, `native.ax.*@1`, and `native.screen.capture@1` (macOS + mock adapter).
  - Build a controlled macOS test fixture window/app for deterministic verification.
- **Phase 2B — Exclusive Control Lock & Visual/Interactive Execution:**
  - Implement `ControlLockManager` (`acquire`, `heartbeat`, `release`, `status`, interruption detection, UI active-control indicator).
  - Implement `native.input.*@1` (`CGEvent` click, type, hotkey, scroll) gated by active lease.
- **Phase 2C — Headless OS Capabilities & Strategy Selector Integration:**
  - Implement `native.fs.*@1` scoped filesystem capabilities.
  - Wire Java Strategy Selector (`Headless` -> `Accessibility` -> `Visual`) with capability discovery and end-to-end verification events.

---

## 11. Acceptance Criteria & Verification Plan

### Automated Tests
1. **Rust Unit Tests (`cargo test -p native-interaction`):**
   - Selector matching, tree depth/node truncation, `ElementRef` expiration, `AXSecureTextField` rejection, path-traversal/symlink-escape rejection, `ControlLockManager` lease acquisition/contention/TTL/interruption, and Axum `X-Native-Token` 401/403 enforcement using the mock adapter.
2. **Java Orchestrator Tests (`./mvnw test`):**
   - Strategy Selector ordering (`HEADLESS` -> `ACCESSIBILITY` -> `VISUAL` fallback and constraint enforcement).
   - `NativeCapabilityClient` serialization/deserialization against contract fixtures and handling of retryable vs. terminal error codes.
   - Policy gate rejecting undeclared capabilities or unapproved `VISUAL_CONTROL`.
3. **Contract Tests:**
   - Shared JSON fixture payloads parsed identically by Rust (`serde_json`) and Java (`Jackson`).

### Fixture & Real-App Verification (macOS)
1. **Controlled Fixture App:** Launch a minimal fixture window containing labeled buttons, text field, secure password field, checkbox, and scroll list; verify discovery, inspection, `press`, `set_value`, `AXSecureTextField` rejection, `screen.capture`, and lock-gated `input.click` / `input.type` end-to-end from Java -> Rust -> Fixture -> Java verification.
2. **Two Unrelated Real macOS Apps:** Validate non-destructive discovery, AX inspection, safe interaction, and independent screenshot capture against at least two unrelated macOS apps (e.g., TextEdit and Calculator/Finder).
3. **Permission & Interruption Recovery:** Verify missing Accessibility / Screen Recording returns structured `PERMISSION_DENIED` with macOS Settings recovery guidance without crashing, and verify user interruption immediately aborts an active `ControlLock` lease.
