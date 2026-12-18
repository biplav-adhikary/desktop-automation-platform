# Feature Specification: 0009 — Cross-Window Compare & Decide (Accessibility-First Hybrid Workflow)

- **Spec ID:** `0009`
- **Status:** `Implemented`
- **Milestone:** `Milestone 7 (Flagship Cross-Window Workflow)` — *Milestone 1: Accessibility-First; Iteration 2: Screenshot + On-Device OCR Fallback*
- **Related Docs:** [AGENTS.md](../../AGENTS.md), [product-vision.md](../../docs/product-vision.md), [high-level-architecture.md](../../docs/high-level-architecture.md)
- **Related ADRs:** [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../../docs/decisions/0006-graalvm-aot-native-packaging.md)

---

## 1. Objective & Context

All four existing workflows (`folder-audit`, `workspace-organizer`, `ai-folder-organizer`, `document-finder`) operate exclusively on local filesystem paths (`native.fs.*`). None yet leverage the platform's **Universal Desktop Interaction Engine** (`native.window.*`, `native.ax.*`) built in Milestones 1–2.

Meanwhile, one of the highest-frequency everyday computer tasks for non-technical users is **comparing options scattered across open windows, browser tabs, and local PDFs**—for example:
- **Shopping & Big Purchases:** Comparing 4 browser tabs for laptops, monitors, appliances, or software plans.
- **Travel & Stays:** Comparing flight options, Airbnb/hotel listings, and a PDF itinerary.
- **Housing & Living:** Comparing apartment listings, rental terms, or moving quotes.
- **Quotes & Offers:** Comparing insurance quotes (PDF + web portal), vendor proposals, or job offers.
- **Custom Decisions:** Weighing any set of open windows/documents against personal criteria.

This specification defines **Compare & Decide** (`workflows/compare-and-decide/workflow.json`), a read-only, privacy-shielded, **Accessibility-first** workflow featuring:
1. A **3-page visual wizard** designed for non-technical users (using declarative `InputSchema` wizard metadata and React Bits accents).
2. **Accessibility-tree observation** (`native.window.list@1`, `native.window.focused@1`, `native.ax.inspect@1`) supporting both live open windows and a **"Snap Active Tab"** tray (for comparing multiple tabs inside a single browser window without Playwright or browser extensions), plus optional local file attachments (`native.fs.extract_text@1`).
3. **Proactive sensitive-screen protection** (explicit warning against sharing bank/payment screens, automatic exclusion of password managers, soft warnings on auth/payment window titles, `AXSecureTextField` omission in Rust, and `SensitiveContentRedactor` local scrubbing).
4. **LLM-generated pure HTML + CSS visual reports** with a user-controlled **`Basic` vs. `Creative`** style toggle, compact Light/Dark palette hints, strict allowlist HTML/CSS sanitization (zero JS, zero external network fetches), and locked-down `<iframe sandbox="" srcDoc>` rendering.

---

## 2. Scope & Explicit Non-Goals

### In Scope (Milestone 1 — Accessibility-First)
- **Declarative Multi-Page Wizard Metadata:** Backward-compatible extension to `InputSchema` / `InputFieldDefinition` (`uiLayout`, `pages`, semantic wizard presentation metadata) so existing single-page workflows remain unchanged while wizard workflows render smoothly page-by-page.
- **Page 1 (Decision Category Gallery):** Visual card picker (`SHOPPING`, `TRAVEL`, `HOUSING`, `QUOTES_OFFERS`, `CUSTOM`) rendered with React Bits (`SpotlightCard`, `BlurText`) and bundled offline no-copyright/illustrated local thumbnails.
- **Page 2 (Accessibility Source Selection & Snap Tab Tray):**
  - Prominent user notice: **"Never share banking, payment, checkout, or password-manager screens."**
  - Read-only Orchestrator endpoints (`GET /api/v1/engine/windows`, `POST /api/v1/engine/windows/snapshot`) relayed through thin Tauri commands (`list_observable_windows`, `capture_window_ax_snapshot`) preserving strict `X-Session-Token` / `X-Native-Token` boundaries.
  - Hard exclusion of own app window and known password managers (enforced in both Rust `scope.rs` and Java `WindowObservationService`); soft warning badges for banking/payment/login window titles.
  - Select multiple open windows **and/or** snap tabs sequentially via structured Accessibility (`native.window.focused@1` + `native.ax.inspect@1`) into a bounded, profile-scoped, TTL-expiring server-side `WindowSnapshotStore`.
  - Optional attachment of local files (`.pdf`, `.docx`, `.txt`, `.md`, `.csv`, etc.) via existing `native.fs.extract_text@1` for mixed portal + PDF comparisons.
  - **Platform Gracefulness:** Live window/tab observation is **macOS-only** in Milestone 1 (until Windows UI Automation replaces `MockPlatformAdapter`). On Windows/non-macOS, Page 2 displays a clear platform capability notice while still allowing multi-file comparisons via `attachedFiles`.
- **Page 3 (Priorities, Optional Notes & Report Style):**
  - Category-tailored tappable priority chips + optional plain-English description (`userNotes`).
  - **Report Style Toggle:**
    - `BASIC` (*Clean & Reliable*): Clean structured HTML + CSS; prompt receives compact active-theme colors (background, surface, primary text, secondary text, accent). Reliable across smaller and local models.
    - `CREATIVE` (*Rich & Creative*): Expressive visual report (cards, comparison grids, CSS bars, callouts); prompt receives only theme polarity (`light` | `dark`) + 1–2 subtle accent hexes so injected colors never clash with creative layouts. Displays an explicit note that smaller/local models may break layout in Creative mode.
- **Privacy Shield & Verification Pipeline (`services/orchestrator/.../capabilities/compare/*`):**
  - Reuses `SensitiveContentRedactor.scrubInlineText()` (not file-level `redact()`, so pages discussing "passwordless login" or "API token limits" are not falsely wiped) to scrub stray keys, tokens, card numbers, SSNs, emails, and phone numbers locally before LLM prompting.
  - Wraps all captured structured AX context and file text in `<untrusted_source id="S1" ...>` anti-prompt-injection delimiters.
  - LLM returns a compact JSON envelope: `{ title, verdictSummary, citedSourceIds, warnings, html }`.
  - Deterministic verifier (`compute.compare.verify_and_sanitize@1`) validates `citedSourceIds` against real captured sources, runs the strict allowlist **HTML/CSS Sanitizer** (`HtmlReportSanitizer`, backed by MIT-licensed `jsoup` DOM allowlist + strict CSS scrubber), and provides a clean fallback layout if `html` is malformed or truncated.
- **Sandboxed Interactive Output View (`ComparisonReportView.tsx`):**
  - Renders sanitized HTML inside `<iframe sandbox="" srcDoc={...}>` with strict CSP (`default-src 'none'; style-src 'unsafe-inline';`) inside a dedicated scrollable viewport (`min-h-[640px] flex-1` + Focus/Expand toggle — never loosening `sandbox=""` for JS height-probing) and minimal neutral reset CSS (no forced background/text color overrides).
  - Trusted React outer chrome displaying verified source badges (`S1`, `S2`, ...), Privacy Shield redaction summary, sparse-AX warnings (when an app exposes minimal accessibility text), and post-execution conversational follow-up refinement via a dedicated `ReportRefinerPort` (`POST /api/v1/executions/{id}/report/refine` on `SUCCEEDED` runs, keeping `PlanRefinerPort` strictly for `AWAITING_APPROVAL` mutating plans).
- **GraalVM AOT Compatibility:** Register all new Jackson DTOs/records in `OrchestratorRuntimeHints`.

### Out of Scope / Explicit Non-Goals (Parked for Iteration 2 / Future)
- **Screenshot + On-Device Apple Vision OCR Fallback (Iteration 2 / v1.1):** Capturing `native.screen.capture@1` + `ocr.rs` when a window's AX tree is sparse (e.g., custom canvas apps, scanned PDFs). Milestone 1 is strictly Accessibility-tree-based for windows and surfaces a clear notice if a selected window exposes very little AX text.
- **Print / Save as PDF Export (Parked for v1.1 unless trivially scoped):** Printing from a `sandbox=""` opaque-origin iframe requires either a dedicated Tauri print-preview helper or a clean exported local `.html` open-in-browser-to-print path without relaxing iframe script isolation. Park full PDF export for v1.1 if it adds scope friction.
- **Playwright / Browser Extension Automation:** No headless browser scraping, DOM injection, or automated tab clicking.
- **Mutating Actions or Form Submission:** Compare & Decide is strictly read-only (`EffectClass.READ`); it never clicks buttons, modifies files, or acquires `ControlLockManager`.
- **Automated Web Browsing / External URL Fetching:** Never fetch external URLs directly from the orchestrator or inside rendered HTML.

---

## 3. Architecture Boundaries & Component Ownership

Per `AGENTS.md` §3–§6, strict process and package boundaries apply:

| Layer | Responsibilities | Explicit Prohibitions |
| :--- | :--- | :--- |
| **Desktop UI (`apps/desktop/src`)** | • Multi-page wizard renderer inside `DynamicWorkflowForm` / `WorkflowConfigView`<br>• Page 1 visual category gallery (React Bits + bundled local thumbnails)<br>• Page 2 window picker, "Snap Active Tab" UX, bank/payment safety warning, optional file picker<br>• Page 3 priority chips, optional notes, Basic/Creative style toggle + small-model notice<br>• `ComparisonReportView` hosting `<iframe sandbox="" srcDoc>` + trusted outer verification/refinement chrome | • Must **never** call the Rust native HTTP server directly<br>• Must **never** render unsanitized LLM HTML via `dangerouslySetInnerHTML`<br>• Must **never** add `allow-scripts` to the report iframe sandbox |
| **Tauri Host (`apps/desktop/src-tauri`)** | • Thin authenticated IPC relay commands (`list_observable_windows`, `capture_window_ax_snapshot`, `delete_window_snapshot`) forwarding to Spring Boot with `X-Session-Token`<br>• Keeps `X-Native-Token` and native Axum routes strictly inaccessible to React | • Must **not** contain LLM logic, HTML sanitization, or workflow state |
| **Native Execution Layer (`crates/native-interaction`)** | • Executes existing read-only OS capabilities (`native.window.list@1`, `native.window.focused@1`, `native.ax.inspect@1`, `native.fs.extract_text@1`)<br>• Enforces macOS Accessibility permission checks (`ensure_accessibility_granted`), hard-blocks password-manager bundle IDs in `scope.rs` (`RESTRICTED_BUNDLE_IDS`), and omits `AXSecureTextField` values in `ax.rs`<br>• Browser-aware AX traversal: supports higher configurable depth/node caps for browsers, enables `AXEnhancedUserInterface` on Chromium/Electron apps when needed so `AXWebArea` is populated, skips empty `AXGroup` container wrappers while preserving semantic AX roles, and uses `AXPosition`/`AXSize` bounds as a tie-breaker in `resolve_ax_window_root` | • Must **not** acquire exclusive control lock or synthesize mouse/keyboard input<br>• Must **not** capture screenshots in Milestone 1 |
| **Orchestration Backend (`services/orchestrator`)** | • `engine/api` & `engine/domain`: Read-only window listing & AX snapshot capture (`WindowObservationService`, `WindowSnapshotStore`), hard password-manager exclusion, sensitive-title flagging<br>• `workflow/model` & `execution/domain`: Backward-compatible wizard `InputSchema` extensions, `List<String>` support in `pathScopeInputFields`, dynamic `allowedAppBundleIds` scoping from selected windows, and `ReportRefinerPort` for post-execution `SUCCEEDED` report refinement<br>• `capabilities/compare/*`: Structured AX context serialization (preserving semantic roles so the LLM distinguishes headings/tables from menu bars/secondary buttons), `SensitiveContentRedactor.scrubInlineText()`, compact theme/style prompt building (`Basic` vs. `Creative`), deterministic source citation verification, `jsoup`-backed `HtmlReportSanitizer`, and `ReportRefinerPort` implementation | • Must **not** call macOS APIs outside `NativeCapabilityClient`<br>• Core `engine/` and `execution/` must **not** depend on `capabilities/compare/*` (use `LocalCapabilityHandler` / `ReportRefinerPort` inversion) |

```mermaid
flowchart LR
    UI["Desktop UI (React)<br/>3-Page Wizard & Sandboxed Iframe"]
    Tauri["Tauri Host (Rust)<br/>Thin IPC Relay (X-Session-Token)"]
    Java["Spring Boot Orchestrator<br/>WindowObservationService + capabilities/compare<br/>Privacy Shield + HtmlReportSanitizer"]
    Native["crates/native-interaction (Axum)<br/>native.window.* + native.ax.inspect@1<br/>+ native.fs.extract_text@1"]
    LLM["ModelGateway (Gemini / OpenAI / Ollama)"]

    UI <-->|"Tauri IPC"| Tauri
    Tauri <-->|"127.0.0.1 HTTP + X-Session-Token"| Java
    Java <-->|"127.0.0.1 HTTP + X-Native-Token"| Native
    Java <-->|"Redacted Prompt + Compact Palette Hint"| LLM
```

---

## 4. Domain Contracts & Interfaces

### 4.1 Workflow Package (`workflows/compare-and-decide/workflow.json`)
- **ID:** `compare-and-decide`
- **Version:** `1.0.0`
- **Category:** `decisions` (with dedicated icon & custom `CompareAndDecideThumb` card thumbnail)
- **Execution Mode:** `AI_POWERED`
- **Connectivity:** `EITHER` (supports cloud Gemini/OpenAI with privacy consent and local Ollama)
- **Reversibility:** `REVERSIBLE` (read-only observation; zero filesystem or app mutations)
- **Interaction Constraints:**
  - `allowedStrategies`: `["HEADLESS", "OBSERVATION", "ACCESSIBILITY"]`
  - `allowVisualControl`: `false`
  - `pathScopeInputFields`: `["attachedFiles"]` (when optional local files are provided)
  - `allowedAppBundleIds`: dynamically scoped from the user's explicitly chosen windows/snapshots (strictly excluding hard-blocked password-manager bundle IDs)

### 4.2 Backward-Compatible Wizard Extension (`InputSchema`)
Extend `InputSchema` with optional fields (defaulting cleanly for existing manifests):
- `uiLayout`: `"FORM"` (default) | `"WIZARD"`
- `pages`: `List<InputPageDefinition>` where each page has `{ id, title, subtitle, fieldNames }`
- Add semantic field types in `InputFieldType` (or presentation hints on `InputFieldDefinition`):
  - `CARD_SELECT` (Page 1 visual category selector with `options` + bundled thumbnail key + subtitle)
  - `WINDOW_SOURCES` (Page 2 open-window multi-select + Snap Active Tab tray + optional local files)
  - `MULTI_SELECT` / `PRIORITY_CHIPS` (Page 3 category-aware priority chips)
  - `SINGLE_SELECT` (`reportStyle`: `BASIC` | `CREATIVE`)

**Declared Workflow Inputs:**
| Field | Page | Type | Required | Description |
| :--- | :--- | :--- | :--- | :--- |
| `decisionCategory` | Page 1 | `CARD_SELECT` | Yes | `SHOPPING`, `TRAVEL`, `HOUSING`, `QUOTES_OFFERS`, `CUSTOM` |
| `selectedWindowIds` | Page 2 | `WINDOW_SOURCES` | Conditional* | Live open window IDs selected from Page 2 |
| `snappedSnapshotIds` | Page 2 | `WINDOW_SOURCES` | Conditional* | Opaque IDs of AX tab/window snapshots captured via "Snap Active Tab" |
| `attachedFiles` | Page 2 | `FILE` (multi) | No | Optional local PDF/DOCX/TXT/MD files to compare alongside open windows |
| `priorities` | Page 3 | `MULTI_SELECT` | No | Category-tailored priority chips (e.g., `Total Cost w/ Fees`, `Free Cancellation`) |
| `userNotes` | Page 3 | `NATURAL_LANGUAGE` | No | Optional plain-English preferences, budget, or specific questions |
| `reportStyle` | Page 3 | `SINGLE_SELECT` | No (default `BASIC`) | `BASIC` (Clean & Reliable) or `CREATIVE` (Rich & Creative — best with larger models) |
| `themeMode` | Auto | `TEXT` (hidden/client) | No (default `DARK`) | Active UI theme (`LIGHT` or `DARK`) injected by client to pick compact palette hints |

*\*Validation rule: At least **2 total sources** (across `selectedWindowIds` + `snappedSnapshotIds` + `attachedFiles`) are required to run a comparison (maximum 8 sources per execution to stay within bounded AX/token budgets).*

### 4.3 Read-Only Window Observation Endpoints & Tauri Commands
1. **`GET /api/v1/engine/windows`** (Tauri relay: `list_observable_windows`)
   - Invokes `native.window.list@1`.
   - Filters out the platform's own app PID/bundle ID and all hard-excluded password managers.
   - Returns `List<ObservableWindowSummary>`:
     ```json
     {
       "windowId": 412,
       "pid": 1820,
       "bundleId": "com.apple.Safari",
       "appName": "Safari",
       "title": "MacBook Pro 14-inch — Apple",
       "isFocused": false,
       "isMinimized": false,
       "sensitiveWarning": false,
       "sensitiveReason": null
     }
     ```
2. **`POST /api/v1/engine/windows/snapshot`** (Tauri relay: `capture_window_ax_snapshot`)
   - Accepts `{ windowId?: number, captureFocused?: boolean, delayMs?: number }` (supports a short optional user countdown e.g. 2–3s so the user can focus a browser tab before snap, or immediate capture of a listed window).
   - Invokes `native.window.focused@1` (if `captureFocused=true`) or resolves `windowId`, rejects hard-excluded password managers with `UNSAFE_TARGET_REJECTED`, invokes read-only `native.ax.inspect@1` (with browser-friendly depth/node limits so `AXWebArea` content is reached without truncating on toolbar chrome), serializes structured AX context preserving semantic roles (`AXHeading`, `AXStaticText`, `AXTable`, `AXCell`, `AXLink`, `AXButton`, `AXMenuBar` — so the LLM weights primary content over secondary buttons/menu chrome), runs `SensitiveContentRedactor.scrubInlineText()` immediately, and stores the redacted bounded context (max `12,000` chars per snapshot) in `WindowSnapshotStore` (in-memory, profile-scoped, max 32 entries, 30-minute TTL, cleared on shutdown).
   - Returns `WindowSnapshotSummary` (metadata only, no raw secret text):
     `{ snapshotId, appName, bundleId, windowTitle, charCount, redactedItemCount, sparseTextWarning, sensitiveWarning, capturedAt }`.
3. **`DELETE /api/v1/engine/windows/snapshot/{snapshotId}`** (Tauri relay: `delete_window_snapshot`)
   - Allows the user to remove a snapped tab from the Page 2 tray immediately, purging it from memory.

### 4.4 Local Orchestrator Capabilities (`capabilities/compare/*`)
| Capability ID | Purpose |
| :--- | :--- |
| `compute.compare.collect_sources@1` | Resolves `snappedSnapshotIds` from `WindowSnapshotStore`, invokes `native.ax.inspect@1` on `selectedWindowIds`, invokes `native.fs.extract_text@1` on `attachedFiles`, runs `SensitiveContentRedactor`, packs bounded `<untrusted_source id="S1" ...>` context (`max ~36,000 chars` total), and computes compact theme/style instructions. |
| `compute.compare.verify_and_sanitize@1` | Validates LLM JSON envelope (`title`, `verdictSummary`, `citedSourceIds`, `warnings`, `html`), drops hallucinated `citedSourceIds` not in `S1..Sn`, runs `HtmlReportSanitizer` on `html`, records sanitizer strip counts/warnings, and generates a deterministic safe fallback HTML fragment if `html` is empty or severely truncated. |

### 4.5 Compact Theme Palette Hints & Prompt Tiers
To avoid token bloat and avoid fighting the LLM's creative styling:
- **When `reportStyle == BASIC`:**
  - System prompt asks for a clean, single-column/table semantic HTML+CSS report (verdict summary, structured comparison table, key differences, hidden gotchas/missing info).
  - Compact theme hint (~30 tokens) using actual tokens from [tokens.css](file:///Users/biplav/Development/Personal%20Projects/desktop-automation-platform/apps/desktop/src/styles/tokens.css):
    - `DARK`: `Theme: dark (bg #14161b, surface #1c1f27, text #f8fafc, secondary #c8d0df, muted #9aa4b8, accent #6366f1)`
    - `LIGHT`: `Theme: light (bg #ffffff, surface #f1f5f9, text #090d16, secondary #1e293b, muted #334155, accent #3730a3)`
- **When `reportStyle == CREATIVE`:**
  - System prompt encourages a polished, visual, magazine/dashboard-grade pure HTML+CSS layout (hero verdict card, visual score bars/pills, comparison grid, "Watch Out / Hidden Gotchas" callouts, pros/cons badges, clear typography)—with strict no-JS and no-external-resource constraints.
  - Compact theme hint (~18 tokens, **no forced bg/surface overrides**):
    - `DARK`: `Theme: dark mode; accent hints #6366f1, #10b981; ensure high contrast.`
    - `LIGHT`: `Theme: light mode; accent hints #3730a3, #065f46; ensure high contrast.`
- **LLM Output Envelope:**
  ```json
  {
    "title": "MacBook Pro 14 vs ThinkPad X1 vs Dell XPS 14",
    "verdictSummary": "Concise 2-sentence bottom-line recommendation.",
    "citedSourceIds": ["S1", "S2", "S3"],
    "warnings": ["Warranty duration was not visible in S2."],
    "html": "<style>...</style><main>...</main>"
  }
  ```

### 4.6 Workflow Execution Steps (`compare-and-decide`)
1. `collect_sources` (`TOOL` → `compute.compare.collect_sources@1`): Collects snapped AX snapshots, inspects live selected windows via `native.ax.inspect@1`, extracts optional attached files via `native.fs.extract_text@1`, applies Privacy Shield, builds bounded `<untrusted_source>` prompt + compact theme/style instructions.
2. `check_sources` (`CONDITION`): Verifies at least 2 usable sources with non-empty text (otherwise routes to an informative error/recovery summary explaining macOS Accessibility permission or sparse window content).
3. `generate_comparison_basic` / `generate_comparison_creative` (`CONDITION` on `inputs.reportStyle` → `StepType.LLM`): Invokes `ModelGateway` with the selected Basic or Creative system prompt and untrusted-source prompt.
4. `verify_and_sanitize` (`TOOL` → `compute.compare.verify_and_sanitize@1`): Verifies `citedSourceIds`, runs `HtmlReportSanitizer`, attaches verified source metadata + Privacy Shield counts + fallback HTML if needed.
5. `verify_report` (`VERIFY`): Asserts `steps.verify_and_sanitize.result.verified == true` and non-empty `sanitizedHtml`.

---

## 5. Security, Permissions & Trust Boundaries

1. **OS Permissions:**
   - Requires macOS **Accessibility** permission (`native.permissions.status@1`). If missing, Page 2 clearly explains why read-only Accessibility access is needed and offers the existing deep-link to System Settings (`accessibilitySettingsUri`) without crashing.
   - Does **not** require Screen Recording permission in Milestone 1.
2. **Banking, Payment & Credential Screen Protection:**
   - **Mandatory User Warning on Page 2:** Prominent notice instructing users *never* to share banking, payment, checkout, or password-manager screens.
   - **Hard-Excluded Password Managers (Defense-in-Depth — Rust + Java):** Windows matching password-manager bundle IDs/names (`com.1password.*`, `com.agilebits.*`, `com.bitwarden.*`, `org.keepassxc.*`, `com.apple.keychainaccess`, `com.apple.Passwords`, etc.) are blocked directly in Rust's `crates/native-interaction/src/scope.rs` (`RESTRICTED_BUNDLE_IDS`, enforcing `AGENTS.md` §4.5 at the OS boundary) AND omitted from `GET /api/v1/engine/windows` / rejected with `UNSAFE_TARGET_REJECTED` in Java's `WindowObservationService`.
   - **Soft-Flagged Sensitive Titles:** Titles matching banking/payment/auth heuristics (`bank`, `checkout`, `payment`, `credit card`, `billing`, `sign in`, `log in`, `2fa`, `authenticator`, `paypal`, `stripe checkout`, `venmo`, `tax return`) display a clear amber warning badge requiring explicit awareness if selected.
   - **OS & Local Redaction:** Rust's `ax.rs` omits `AXSecureTextField` values during inspection (`to_node`) and `validate_element_role_not_sensitive` blocks secure-field actions; Java's `SensitiveContentRedactor.scrubInlineText()` scrubs inline card numbers, SSNs, keys, bearer tokens, emails, and phone numbers locally before any text reaches `ModelGateway` (without triggering whole-source file surrogates on ordinary product terms).
3. **Untrusted Input & Prompt Injection Defense:**
   - All captured AX text and attached file text is wrapped in `<untrusted_source id="S1" ...>` tags (with closing-tag neutralization) and explicitly marked untrusted in system prompts.
4. **Three-Layer Pure HTML + CSS Security Boundary (Zero JS, Zero Network):**
   - **Layer 1 (Prompt):** Explicitly forbids `<script>`, JavaScript, event handlers, forms, external URLs, and remote images/fonts.
   - **Layer 2 (`HtmlReportSanitizer` in Java):** Allowlist-based HTML and CSS sanitizer that:
     - Allows only safe structural/formatting elements (`main`, `article`, `section`, `header`, `footer`, `div`, `span`, `h1`–`h6`, `p`, `ul`, `ol`, `li`, `table`, `thead`, `tbody`, `tfoot`, `tr`, `th`, `td`, `dl`, `dt`, `dd`, `strong`, `em`, `b`, `i`, `small`, `code`, `pre`, `blockquote`, `hr`, `br`, `details`, `summary`, `figure`, `figcaption`, `mark`, `style`).
     - Rejects/strips `<script>`, `<iframe>`, `<object>`, `<embed>`, `<applet>`, `<form>`, `<input>`, `<button>`, `<textarea>`, `<select>`, `<meta>`, `<link>`, `<base>`, `<audio>`, `<video>`, `<img>`, `<svg>` (or disallows all external refs/scripts strictly; blocking `<img>` and `<svg>` in Milestone 1 eliminates SVG `<script>`/`<foreignObject>` and image-tracking vectors cleanly while pure CSS bars/cards/Unicode icons remain rich).
     - Allows only safe attributes (`class`, `id`, `style`, `colspan`, `rowspan`, `scope`, `open`, `aria-label`, `role`, `title`, `data-source-id`) and strips **all** `on*` event handlers, `href`, `src`, `srcset`, `action`, `formaction`.
     - Sanitizes both `<style>` blocks and inline `style=""` attributes to strip `@import`, `url(...)`, `expression(...)`, `-moz-binding`, `behavior:`, `javascript:`, and `</style>` breakout sequences.
   - **Layer 3 (Sandboxed Iframe + CSP):** React wraps the sanitized HTML inside a minimal document shell rendered in `<iframe sandbox="" title="..." srcDoc={...} />` with:
     ```html
     <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline';">
     ```
     With `sandbox=""` (zero permissions tokens), the iframe has an opaque origin, zero JavaScript execution, zero network access, zero form submission, zero popups/top navigation, and zero access to Tauri IPC or host DOM.
5. **Cloud Privacy Consent & Biometric Vault:**
   - Enforces existing Spec 0005 cloud privacy consent (`privacyAcknowledgedAt`) and Spec 0008 lazy Touch ID unlock (`ModelConfigProvider`) when using cloud providers; works fully offline with Ollama.
6. **Logging Hygiene:**
   - Captured window text and generated HTML are never written to application logs. Only source counts, char counts, redaction counts, sanitizer strip counts, and model token/latency telemetry are logged.

---

## 6. Reliability, Verification & Failure Handling

- **Sparse Accessibility Tree Handling:** Some Electron or custom-canvas apps expose very few AX text nodes. If a captured source yields `< 120` chars of semantic AX text, mark `sparseTextWarning: true` in Page 2 preview and in the outer trusted chrome so the user immediately understands why a source had limited data (and preparing the clean seam for Iteration 2's Screenshot + Apple Vision OCR fallback).
- **Closed / Minimized Window Recovery:** If a live selected window is closed before execution starts, `compute.compare.collect_sources@1` records a clear per-source warning; if ≥ 2 other sources remain valid, comparison proceeds with a visible banner noting the unavailable window; if `< 2` remain, execution fails cleanly with an actionable recovery message.
- **Malformed / Truncated HTML Fallback:** If a smaller LLM hits `maxOutputTokens` or omits valid HTML, `compute.compare.verify_and_sanitize@1` detects empty/broken sanitized output and deterministically renders a clean fallback HTML card from `title`, `verdictSummary`, `warnings`, and verified `citedSourceIds`—never a blank iframe.
- **Snapshot Lifecycle & Cleanup:** `WindowSnapshotStore` bounds memory (max 32 snapshots, max 12 KB text each, 30-minute TTL) and evicts expired entries automatically; execution persists only the verified comparison summary and sanitized HTML result in SQLite so history views remain fast and self-contained.
- **No Unintended Side Effects:** All steps are idempotent and read-only; cancellation or backend restart leaves zero mutated files or windows behind.

---

## 7. Phased Delivery Plan

### Phase 1 — Native AX Hardening, Backend Window Observation & Sanitizer Foundation (`crates/native-interaction` + `services/orchestrator` + `apps/desktop/src-tauri`)
1. Harden `crates/native-interaction`: add password-manager bundle IDs to `RESTRICTED_BUNDLE_IDS` in `scope.rs`, raise browser-friendly AX inspection depth/node caps, enable `AXEnhancedUserInterface` on Chromium/Electron apps when needed so `AXWebArea` populates, collapse empty `AXGroup` wrappers while preserving semantic AX roles, and add `AXPosition`/`AXSize` bounds tie-breaking to `resolve_ax_window_root` in `ax.rs`.
2. Add `WindowObservationService`, `WindowSnapshotStore`, password-manager exclusion list, and sensitive-title detector in `engine/domain/`.
3. Expose `GET /api/v1/engine/windows`, `POST /api/v1/engine/windows/snapshot`, and `DELETE /api/v1/engine/windows/snapshot/{snapshotId}` in `EngineController`, plus thin Tauri IPC relays in `engine_commands.rs`.
4. Add MIT-licensed `jsoup` to `services/orchestrator/pom.xml` (verify GraalVM AOT compatibility) and implement `HtmlReportSanitizer` (`jsoup` `Safelist` + strict CSS scrubber) with comprehensive XSS & zero-JS network exfiltration unit tests.
5. Extend `InputSchema` / `InputFieldDefinition` / `InputFieldType` backward-compatibly for declarative wizard pages, extend `WorkflowRuntimeService` to support `List<String>` in `pathScopeInputFields` (`attachedFiles`) + dynamic `allowedAppBundleIds` from selected windows + `ReportRefinerPort` (`POST /api/v1/executions/{id}/report/refine` on `SUCCEEDED` runs), and register all new DTOs in `OrchestratorRuntimeHints`.

### Phase 2 — Compare & Decide Capabilities & Workflow (`services/orchestrator` + `workflows/`)
1. Implement `capabilities/compare/*` (`CollectComparisonSourcesHandler` preserving structured AX roles + `scrubInlineText()`, `VerifyAndSanitizeComparisonHandler`, compact palette/prompt builder for `BASIC` vs. `CREATIVE`, and `CompareReportRefiner` implementing `ReportRefinerPort`).
2. Add `workflows/compare-and-decide/workflow.json` and workflow validation tests.

### Phase 3 — 3-Page Wizard UI & Sandboxed Report View (`apps/desktop/src`)
1. Bundle local no-copyright/illustrated category thumbnails for Page 1 (`Shopping`, `Travel`, `Housing`, `Quotes & Offers`, `Custom`) and build `CompareAndDecideThumb` for the Workflow Home grid.
2. Add generic wizard rendering to `DynamicWorkflowForm` / `WorkflowConfigView` (Page 1 visual gallery with React Bits `SpotlightCard`/`BlurText`; Page 2 Open Windows picker + "Snap Active Tab" tray + bank/payment warning banner + macOS-only notice on Windows + optional file attachment; Page 3 priority chips + optional notes + `Basic` / `Creative` style toggle with small-model note).
3. Build `ComparisonReportView` with `<iframe sandbox="" srcDoc>` (strict CSP, neutral reset, scrollable `min-h-[640px] flex-1` viewport + Focus/Expand toggle), trusted outer verification badges, Privacy Shield badge, sparse-AX warnings, and post-execution follow-up refinement.

### Phase 4 — Verification & GraalVM AOT Check
1. Run full Rust (`fmt`, `clippy`, `test`), Java (`spotless:check`, `test`), Frontend (`format:check`, `lint`, `build`, `test`), and GraalVM AOT native build validation (`pnpm build:orchestrator:native`).
2. Manual macOS end-to-end verification across Safari/Chrome tabs (via Snap Active Tab), Preview PDFs, and both `Basic` and `Creative` modes in Light & Dark themes.

### Iteration 2 (Follow-Up Milestone — Out of Scope for v1)
- Plug in `native.screen.capture@1` + on-device Apple Vision OCR (`ocr.rs`) as an automatic fallback when `sparseTextWarning == true` (with macOS Screen Recording permission onboarding).
- Add scanned-PDF page rasterization → Vision OCR in `doc_extract.rs`.
- Add polished **Print / Save as PDF** export for the sanitized HTML report.

---

## 8. Acceptance Criteria & Verification Plan

- **Unit Tests (Java):**
  - `HtmlReportSanitizerTest`: Verifies `<script>`, `onclick`/`onerror`, `javascript:`, `<iframe/object/embed/form/link/meta/img/svg>`, CSS `url(https://...)`, `@import`, `expression(...)`, and `</style>` breakouts are 100% stripped while clean semantic HTML + safe CSS (Flexbox/Grid, gradients, colors, tables, badges) passes intact.
  - `WindowObservationServiceTest`: Verifies own app and password managers (`1Password`, `Bitwarden`, `Keychain Access`, `Passwords`) are excluded/rejected, and banking/checkout/login titles receive `sensitiveWarning = true`.
  - `CollectComparisonSourcesHandlerTest` & `VerifyAndSanitizeComparisonHandlerTest`: Verifies Privacy Shield redaction of card numbers/keys/emails, `<untrusted_source>` delimiter escaping, hallucinated `citedSourceIds` removal, compact palette hints (`Basic` vs. `Creative`), and graceful fallback HTML when LLM HTML is empty/broken.
- **Contract & Workflow Tests:**
  - Existing workflows (`folder-audit`, `workspace-organizer`, `ai-folder-organizer`, `document-finder`) continue loading and validating identically after `InputSchema` wizard extensions.
  - `compare-and-decide` manifest passes `WorkflowValidator` and executes end-to-end against mocked `NativeCapabilityClient` and `ModelGateway`.
- **Frontend Tests (Vitest / React Testing Library):**
  - 3-page wizard navigation (Page 1 click-to-advance, Page 2 bank/payment warning visibility, Snap Tab tray add/remove, ≥ 2 sources validation, Page 3 priority chips + `Basic`/`Creative` toggle + small-model disclaimer).
  - `ComparisonReportView` renders `<iframe sandbox="">` with strict CSP `<meta>` in `srcDoc`, never uses `dangerouslySetInnerHTML`, and displays verified source chips & Privacy Shield summary outside the iframe.
- **Manual / End-to-End Verification on macOS:**
  - Compare 3–4 browser tabs (using "Snap Active Tab") in Safari/Chrome and a mixed scenario (1 browser window + 2 local PDF quotes).
  - Verify both `Basic` and `Creative` report styles in both **Dark** and **Light** app themes.
  - Verify Accessibility permission missing state recovers cleanly with System Settings guidance.
  - Verify `pnpm build:orchestrator:native` succeeds with all new DTOs registered in `OrchestratorRuntimeHints`.

---

## 9. Deferred Decisions (Tracked for Implementation / Iteration 2)

1. **Print / Save as PDF Mechanism (v1.1):** Decide between a Tauri-mediated print-preview window vs. exporting a self-contained sanitized `.html` file opened in the default browser for native macOS Print → Save as PDF, ensuring the in-app `<iframe sandbox="">` isolation is never weakened.
2. **Iteration 2 OCR Fallback Threshold:** Tune the `sparseTextWarning` character threshold empirically after testing real Safari, Chrome, Arc, Preview, and Mail windows in Milestone 1.
3. **Windows UI Automation Adapter (Future):** Live window observation on Windows will activate automatically once a native Windows UI Automation adapter replaces `MockPlatformAdapter` in `crates/native-interaction`.
