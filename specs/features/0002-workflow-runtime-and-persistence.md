# Feature Specification: Workflow Runtime & SQLite Persistence

- **Spec ID:** `0002`
- **Status:** `Implemented`
- **Milestone:** `Milestone 3`
- **Related Docs:** [AGENTS.md](../../AGENTS.md), [product-vision.md](../../docs/product-vision.md), [high-level-architecture.md](../../docs/high-level-architecture.md)
- **Related ADRs:** [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md)

---

## 1. Objective & Context

Build the durable **Workflow Runtime, Package Loader, Execution Journal, and SQLite Persistence** layer inside `services/orchestrator` so reusable workflows can be discovered, validated, executed deterministically (or paused for user approval/permission), checkpointed to local SQLite, recovered safely after restarts, and observed by **any client** (the Tauri desktop app today, or a CLI / future mobile companion app).

This milestone establishes the core runtime foundation on top of the **Desktop Execution Engine** (`Spec 0001`), while keeping the orchestrator strictly decoupled from any specific UI technology and from LLM providers (which plug in during Milestone 4).

---

## 2. Scope & Explicit Non-Goals

### In Scope
- **Client-Agnostic Orchestrator APIs:** Versioned REST endpoints (`/api/v1/workflows`, `/api/v1/executions`, approvals, pause/resume/cancel, cursor-based event replay, action journal) with zero Tauri/React coupling.
- **Declarative JSON Workflow Packages (`workflows/<id>/workflow.json`):**
  - Package loader, semver/schema validator, and SQLite metadata index (`workflow_packages`).
  - Semantic, UI-independent `inputSchema` definitions.
  - Built-in execution step primitives: `TOOL`, `CONDITION`, `APPROVAL`, `VERIFY`, plus reserved `LLM` primitive contract (returning a clean `UNSUPPORTED_IN_RUNTIME` / `MODEL_NOT_CONFIGURED` error until Milestone 4 attaches the `ModelGateway`).
- **Durable 10-State Execution Machine:**
  - `QUEUED`, `VALIDATING`, `AWAITING_PERMISSION`, `RUNNING`, `AWAITING_APPROVAL`, `PAUSED`, `COMPENSATING`, `SUCCEEDED`, `FAILED`, `CANCELLED`.
  - Transactional checkpointing in SQLite before material side effects.
  - Cooperative `pause`, `resume`, `cancel`, and `approve` / `reject` controls.
  - Safe startup crash-recovery reconciliation for interrupted executions.
- **SQLite Persistence, Profile Tenancy & Flyway Migrations:**
  - `spring-boot-starter-jdbc` (`JdbcClient`) + `org.xerial:sqlite-jdbc` + `flyway-core`.
  - SQLite `WAL` mode, `foreign_keys=ON`, `busy_timeout=5000`, and versioned SQL migrations (`V1__workflow_runtime_schema.sql`).
  - Early **local profile tenancy** (`profiles` table with seeded `'default'` profile, `profile_id` foreign key on all execution/event/approval/journal tables, and tenant-scoped repository queries) so multiple local user profiles can be enabled later without destructive schema migrations.
  - Access-pattern-driven composite and partial indexes across all runtime tables.
  - Persistent `execution_events` (replacing the in-memory-only `ExecutionEventHub`) and `action_journal` (recording material actions, reversibility, and compensation metadata).
- **Desktop Host Readiness (Optional Thin Prep Only):**
  - Keep Rust-mediated command/event forwarding cleanly extensible in `apps/desktop/src-tauri` without building React workflow UI views in this milestone.
- **One Safe Built-In Deterministic Smoke Workflow (`workflows/folder-audit/workflow.json`):**
  - Read-only / safe deterministic workflow exercising `TOOL` (`native.fs.list@1`), `APPROVAL`, `CONDITION`, and `VERIFY` to prove the full runtime end-to-end.

### Out of Scope / Non-Goals
- **React UI screens** (Workflow Catalogue, dynamic form renderer, execution timeline, history UI — deferred to a dedicated UI milestone).
- **LangChain4j & LLM provider integrations** (Milestone 4).
- **Full MVP representative workflows** (Downloads Tidy-Up, Document Finder, Smart Document Organizer — Milestones 4–6).
- **Third-party untrusted executable plugins or workflow marketplace** (`AGENTS.md` §12).
- **Remote/mobile network exposure or multi-user authentication** (the orchestrator remains strictly `127.0.0.1` loopback for MVP; the API contract is designed to be client-agnostic so remote/mobile gateway adapters can be layered later without rewriting orchestration logic).

---

## 3. Architecture Boundaries & Component Ownership

Per `AGENTS.md` §3–§6, the orchestrator must operate as a self-contained, client-agnostic local runtime:

| Layer | Responsibilities in Milestone 3 | Explicit Prohibitions |
| --- | --- | --- |
| **Java / Spring Boot**<br>*(Orchestration Layer)* | • Load, validate, and index `workflows/*/workflow.json` packages<br>• Validate user inputs against workflow `inputSchema`<br>• Own the 10-state execution machine, checkpoints, approvals, pause/resume/cancel, and crash recovery<br>• Persist executions, ordered events, approvals, and action journal in SQLite via `JdbcClient` + Flyway<br>• Dispatch capability steps through `DesktopExecutionEngine` (`Spec 0001`)<br>• Expose clean, client-agnostic `/api/v1/workflows` and `/api/v1/executions` APIs | • Must **not** import or depend on Tauri, React, or UI widget types<br>• Must **not** call OS/filesystem APIs directly for workflow side effects (must go through `DesktopExecutionEngine` -> Rust capability contracts)<br>• Must **not** couple workflow domain classes to Spring annotations |
| **Rust**<br>*(Native Execution Layer + Desktop Host)* | • Continues executing all OS/filesystem/AX/visual capabilities via `crates/native-interaction`<br>• Acts purely as one desktop client adapter mediating between React and Spring Boot (`X-Session-Token` kept in Rust) | • Must **not** own workflow state machines, approvals, SQLite persistence, or workflow definitions |
| **Future Clients**<br>*(Desktop UI, CLI, Mobile Companion)* | • Consume `/api/v1/workflows` and `/api/v1/executions` via authenticated transport adapters<br>• Render forms dynamically from `inputSchema` and replay progress via `afterSequence` | • Must **not** contain workflow execution logic or bypass orchestrator policy gates |

```mermaid
flowchart TB
    subgraph Clients["Client Adapters (Decoupled from Orchestrator)"]
        Tauri["Desktop Host (Rust / Tauri)<br/>Mediates React UI + X-Session-Token"]
        Future["Future Clients<br/>(CLI / Mobile Gateway)"]
    end

    subgraph Orchestrator["Java / Spring Boot (Client-Agnostic Workflow Runtime)"]
        API["REST API (/api/v1/workflows, /api/v1/executions)"]
        Loader["WorkflowPackageLoader & Validator<br/>(workflows/*/workflow.json)"]
        Runtime["WorkflowRuntimeService<br/>(10-State Machine + Checkpoints + Recovery)"]
        Steps["Step Runner<br/>(TOOL | CONDITION | APPROVAL | VERIFY | LLM slot)"]
        Engine["DesktopExecutionEngine<br/>(StrategySelector + PolicyValidator + Verifier)"]
        Repo["SQLite Persistence Layer<br/>(JdbcClient + Flyway WAL DB)"]
        API --> Loader
        API --> Runtime
        Runtime --> Steps --> Engine
        Runtime <--> Repo
        Loader <--> Repo
    end

    subgraph Rust["Rust Native Execution Layer (crates/native-interaction)"]
        Native["Axum Loopback Capability Server<br/>(127.0.0.1 + X-Native-Token)"]
    end

    Tauri <-->|"Loopback HTTP + X-Session-Token"| API
    Future -.->|"Same /api/v1 Contract"| API
    Engine <-->|"Loopback HTTP + X-Native-Token"| Native
```

---

## 4. Workflow Package Format (`workflows/<id>/workflow.json`)

Workflow packages live under the repository-level `workflows/` directory (overridable via `ORCHESTRATOR_WORKFLOWS_DIR`). Each package is an immutable, versioned folder containing `workflow.json` (pure domain model with zero Spring or UI dependencies):

```json
{
  "schemaVersion": "1.0",
  "id": "folder-audit",
  "version": "1.0.0",
  "name": "Folder Audit",
  "description": "Inspects a user-selected folder and summarizes its entries after confirmation.",
  "category": "file-management",
  "executionMode": "DETERMINISTIC",
  "connectivity": "OFFLINE_CAPABLE",
  "reversibility": "REVERSIBLE",
  "inputSchema": {
    "fields": [
      {
        "name": "targetDirectory",
        "label": "Target Folder",
        "type": "DIRECTORY",
        "required": true,
        "description": "Folder to inspect within approved permissions."
      },
      {
        "name": "requireConfirmation",
        "label": "Require Approval Before Summary",
        "type": "BOOLEAN",
        "required": false,
        "defaultValue": true
      }
    ]
  },
  "requiredCapabilities": ["native.fs.list@1"],
  "interactionConstraints": {
    "allowedStrategies": ["HEADLESS", "OBSERVATION"],
    "allowVisualControl": false,
    "pathScopeInputFields": ["targetDirectory"],
    "allowedAppBundleIds": []
  },
  "steps": [
    {
      "id": "list_entries",
      "name": "List folder entries",
      "type": "TOOL",
      "capabilityId": "native.fs.list@1",
      "arguments": {
        "path": "{{inputs.targetDirectory}}"
      },
      "next": "check_confirmation"
    },
    {
      "id": "check_confirmation",
      "name": "Check approval preference",
      "type": "CONDITION",
      "expression": {
        "left": "{{inputs.requireConfirmation}}",
        "operator": "EQUALS",
        "right": true
      },
      "onTrue": "confirm_audit",
      "onFalse": "verify_entries"
    },
    {
      "id": "confirm_audit",
      "name": "Approve audit report",
      "type": "APPROVAL",
      "prompt": "Confirm generating summary for {{inputs.targetDirectory}}.",
      "next": "verify_entries"
    },
    {
      "id": "verify_entries",
      "name": "Verify entries were retrieved",
      "type": "VERIFY",
      "assertion": {
        "path": "steps.list_entries.result.entries",
        "operator": "EXISTS"
      }
    }
  ]
}
```

### 4.1 Semantic Input Types (`inputSchema.fields[].type`)
Client-agnostic semantic types so desktop, CLI, or mobile apps can render appropriate controls:
`TEXT`, `NATURAL_LANGUAGE`, `DIRECTORY`, `FILE`, `BOOLEAN`, `SINGLE_SELECT`, `MULTI_SELECT`, `DATE_RANGE`.

### 4.2 Supported Step Primitives
| Primitive | Purpose | Behavior |
| --- | --- | --- |
| `TOOL` | Invoke a registered capability | Resolves template bindings (`{{inputs.*}}`, `{{steps.*}}`), enforces `CapabilityPolicyValidator`, calls `DesktopExecutionEngine.executeStep(...)`, records `action_journal` for mutating effects, and checkpoints output. |
| `CONDITION` | Deterministic branching | Evaluates safe declarative operators (`EQUALS`, `NOT_EQUALS`, `EXISTS`, `GT`, `LT`, `CONTAINS`) without arbitrary script eval; routes to `onTrue` or `onFalse`. |
| `APPROVAL` | Explicit human gate | Persists a `PENDING` record in `execution_approvals`, transitions execution to `AWAITING_APPROVAL`, emits `APPROVAL_REQUIRED` event, and suspends until a client submits `APPROVE` or `REJECT`. |
| `VERIFY` | Post-step assertion | Evaluates expected state/evidence assertions (`EXISTS`, `EQUALS`, `NON_EMPTY`) and fails the execution cleanly if unmet (`AGENTS.md` Invariant #14 & #18). |
| `LLM` *(Reserved)* | AI reasoning step slot | Parsed and validated in manifests; returns a structured `MODEL_NOT_CONFIGURED` failure until Milestone 4 attaches the `ModelGateway`. |

### 4.3 Package Validation Rules
On startup (and reload), `WorkflowPackageLoader` validates:
- Unique `(id, version)` pairs and valid SemVer.
- Valid `schemaVersion`, `executionMode`, `connectivity`, and `reversibility`.
- Every `TOOL` step's `capabilityId` is declared in `requiredCapabilities`.
- Step graph has a valid entry step, no unknown `next` / `onTrue` / `onFalse` targets, and no unconditional infinite cycles (bounded step execution limit per run, default `100` steps).
- Invalid packages are logged clearly and rejected without crashing valid packages.

---

## 5. Durable Execution State Machine & Recovery

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> VALIDATING
    VALIDATING --> AWAITING_PERMISSION : Missing OS/user grant
    VALIDATING --> RUNNING : Preflight OK
    VALIDATING --> FAILED : Invalid inputs or manifest
    AWAITING_PERMISSION --> VALIDATING : Revalidate after grant
    AWAITING_PERMISSION --> CANCELLED
    RUNNING --> AWAITING_APPROVAL : Approval node reached
    RUNNING --> PAUSED : Pause requested or control interrupted
    RUNNING --> COMPENSATING : Failure with compensatable journal entries
    RUNNING --> SUCCEEDED : Final step verified
    RUNNING --> FAILED : Step or verification failure
    RUNNING --> CANCELLED
    AWAITING_APPROVAL --> RUNNING : Approved
    AWAITING_APPROVAL --> CANCELLED : Rejected or cancelled
    PAUSED --> RUNNING : Resumed from checkpoint
    PAUSED --> CANCELLED
    COMPENSATING --> FAILED : Rollback complete
    COMPENSATING --> CANCELLED : Cancel rollback complete
    SUCCEEDED --> [*]
    FAILED --> [*]
    CANCELLED --> [*]
```

### 5.1 Checkpointing & Cooperative Lifecycle Controls
- **Atomic Checkpoint + Event:** Before advancing to the next step (and on every state transition), the runtime commits the updated `executions` row (`state`, `current_step_id`, `checkpoint_json`) and inserts the corresponding `execution_events` row in the **same SQLite transaction**.
- **Pause:** Sets a cooperative pause flag on the active execution context; after the in-flight step completes (or immediately if interrupted), the runtime checkpoints the next `current_step_id` and transitions to `PAUSED`.
- **Resume:** Allowed from `PAUSED` or `AWAITING_PERMISSION` (re-entering `VALIDATING` if permissions changed); resumes execution from `current_step_id` using persisted `checkpoint_json`.
- **Cancel:** Allowed from any non-terminal state; sets the cancellation token, releases/interrupts any active visual control lock, transitions to `CANCELLED` (or `COMPENSATING` -> `CANCELLED` if safe compensations exist).
- **Startup Crash Recovery:** On Spring Boot startup, `ExecutionRecoveryService` scans SQLite for any execution left in `RUNNING` or `VALIDATING` from a previous terminated JVM process and transitions it cleanly to `PAUSED` (at its last committed checkpoint) with an `EXECUTION_RECOVERED_PAUSED` event — never silently re-running an in-flight side effect.

---

## 6. SQLite Persistence & Flyway Migrations

### 6.1 Technology Stack & Configuration ([ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md))
- Dependencies in `services/orchestrator/pom.xml`:
  - `org.springframework.boot:spring-boot-starter-jdbc` (uses Spring `JdbcClient` + `DataSourceTransactionManager`)
  - `org.xerial:sqlite-jdbc`
  - `org.flywaydb:flyway-core`
- Database location:
  - Default on macOS: `~/Library/Application Support/DesktopAutomationPlatform/orchestrator.db` (parent directory auto-created).
  - Overridable via `ORCHESTRATOR_DB_PATH` (and temp file / `:memory:` for automated tests).
- Connection PRAGMAs applied on datasource initialization:
  - `PRAGMA journal_mode=WAL;` (concurrent readers + writer safety)
  - `PRAGMA foreign_keys=ON;`
  - `PRAGMA busy_timeout=5000;`

### 6.2 Core Schema & Profile Tenancy (`V1__workflow_runtime_schema.sql`)

To support multiple local user profiles in the future without invasive table rewrites, all execution-scoped tables carry a mandatory `profile_id` referencing `profiles(id)` (seeded with `'default'`), and all repository queries enforce `profile_id` filtering by default. Built-in first-party workflows stay shared (`owner_profile_id IS NULL`), while future user-specific workflows can set `owner_profile_id`.

| Table | Purpose & Key Columns |
| --- | --- |
| `profiles` | Local user profile registry: `id` (PK, seeded `'default'`), `display_name`, `is_default`, `created_at`, `updated_at`. |
| `workflow_packages` | Indexed catalog of validated packages: `id`, `version`, `owner_profile_id` (nullable FK -> `profiles(id)`; `NULL` = built-in shared), `name`, `description`, `category`, `execution_mode`, `connectivity`, `reversibility`, `manifest_json`, `checksum`, `source_path`, `loaded_at`. Primary key `(id, version)`. |
| `executions` | Durable run state: `id` (PK), `profile_id` (FK -> `profiles(id)`), `workflow_id`, `workflow_version`, `state`, `inputs_json`, `scope_json`, `current_step_id`, `checkpoint_json`, `summary_json`, `error_json`, `created_at`, `updated_at`, `completed_at`. |
| `execution_events` | Append-only ordered audit & UI stream: `sequence` (`INTEGER PRIMARY KEY AUTOINCREMENT`), `profile_id` (FK -> `profiles(id)`), `execution_id` (FK -> `executions(id)`), `state`, `type`, `message`, `step_id`, `payload_json`, `created_at`. |
| `execution_approvals` | Pending & resolved approval gates: `id` (PK), `profile_id` (FK -> `profiles(id)`), `execution_id` (FK -> `executions(id)`), `step_id`, `status` (`PENDING`, `APPROVED`, `REJECTED`), `prompt`, `impact_json`, `decision_note`, `created_at`, `decided_at`. |
| `action_journal` | Reversible operation log: `id` (PK), `profile_id` (FK -> `profiles(id)`), `execution_id` (FK -> `executions(id)`), `step_id`, `capability_id`, `effect_class`, `reversibility`, `request_summary_json`, `evidence_json`, `compensation_json`, `status` (`RECORDED`, `COMPENSATED`, `COMPENSATION_FAILED`), `created_at`. |

### 6.3 Indexing Strategy

Indexes are designed around actual query access patterns, placing `profile_id` first on tenant-scoped reads and using **partial indexes** for small hot sets (active runs, pending approvals, compensatable actions) so completed history does not bloat hot operational indexes:

| Index Name | Table & Definition | Query Pattern Served |
| --- | --- | --- |
| `idx_profiles_single_default` | `UNIQUE ON profiles(is_default) WHERE is_default = 1` | Enforces at most one default profile at the DB level. |
| `idx_workflow_packages_owner_cat` | `ON workflow_packages(owner_profile_id, category, id)` | Catalogue listing filtered by profile visibility and category. |
| `idx_executions_profile_created` | `ON executions(profile_id, created_at DESC)` | Main profile execution history feed without temp sorting. |
| `idx_executions_profile_state_created` | `ON executions(profile_id, state, created_at DESC)` | Filtered history by lifecycle state (`PAUSED`, `FAILED`, etc.). |
| `idx_executions_profile_wf_created` | `ON executions(profile_id, workflow_id, created_at DESC)` | Per-workflow execution history within a profile. |
| `idx_executions_active_recovery` | `ON executions(updated_at) WHERE state IN ('RUNNING','VALIDATING')` | Fast startup crash-recovery scan ordered by `updated_at` with zero temp sort (stays empty during idle). |
| `idx_execution_events_profile_exec_seq` | `ON execution_events(profile_id, execution_id, sequence)` | Cursor-based event replay (`WHERE profile_id=? AND execution_id=? AND sequence>? ORDER BY sequence ASC`) with zero temp sort. |
| `idx_approvals_profile_pending` | `ON execution_approvals(profile_id, created_at) WHERE status = 'PENDING'` | Fast pending-approvals inbox per profile. |
| `idx_approvals_profile_exec` | `ON execution_approvals(profile_id, execution_id, created_at)` | Looking up approvals belonging to a specific execution. |
| `idx_action_journal_profile_exec_created` | `ON action_journal(profile_id, execution_id, created_at)` | Chronological execution audit & result summary view. |
| `idx_action_journal_compensatable` | `ON action_journal(profile_id, execution_id, created_at DESC) WHERE status = 'RECORDED' AND reversibility IN ('REVERSIBLE','COMPENSATABLE')` | Reverse-chronological lookup of actions eligible for undo/compensation. |

---

## 7. Client-Agnostic Orchestrator REST API (`/api/v1/...`)

All endpoints sit behind `LocalBoundaryFilter` (`127.0.0.1` loopback + `X-Session-Token` + origin validation) and use explicit request/response DTOs. Requests may include an optional `X-Profile-Id` header (defaulting to `'default'` when omitted; unknown profile IDs return `404` / `400`). Every execution, approval, event, and journal query is strictly isolated to the resolved `profile_id`:

| Method & Path | Purpose |
| --- | --- |
| `GET /api/v1/workflows` | List discovered, validated workflow packages (metadata, execution mode, connectivity, required capabilities). |
| `GET /api/v1/workflows/{id}` | Retrieve full workflow detail including `inputSchema`, constraints, and reversibility. |
| `POST /api/v1/executions` | Start a new workflow execution (`workflowId`, optional `workflowVersion`, `inputs`, `grantedScope`, `allowVisualControl`). Returns `201 Created` with initial `ExecutionResponse`. |
| `GET /api/v1/executions` | List execution history (filterable by `state` / `workflowId`, newest first, bounded `limit`). |
| `GET /api/v1/executions/{id}` | Get full execution state, active `pendingApproval`, checkpoint progress, summary, and error details. |
| `POST /api/v1/executions/{id}/pause` | Request cooperative pause (`202 Accepted` or updated state). |
| `POST /api/v1/executions/{id}/resume` | Resume a `PAUSED` or `AWAITING_PERMISSION` execution from its checkpoint. |
| `POST /api/v1/executions/{id}/cancel` | Cancel an active, paused, or approval-waiting execution. |
| `POST /api/v1/executions/{id}/approvals/{approvalId}` | Submit approval decision (`decision`: `APPROVE` \| `REJECT`, optional `note`). |
| `GET /api/v1/executions/{id}/events?afterSequence=0` | Cursor-based ordered event replay for any client (Tauri desktop event relay, CLI, or future mobile client). |
| `GET /api/v1/executions/{id}/journal` | Retrieve recorded material actions and reversibility/compensation entries for an execution. |

---

## 8. Security, Permissions & Trust Boundaries

1. **Input Validation & Scope Derivation:** All workflow inputs are validated against `inputSchema` during `VALIDATING`. Only fields explicitly declared in `interactionConstraints.pathScopeInputFields` (and confirmed in `grantedScope`) are bound into `InvocationScope.allowedPaths`.
2. **Untrusted Step Output Isolation:** Values returned by `TOOL` capabilities (marked `untrustedData: true`) are stored strictly as data in `checkpoint_json`; they can never inject new `requiredCapabilities`, widen `InvocationScope`, or bypass `APPROVAL` steps.
3. **No Secret Persistence:** API keys, `X-Session-Token`, `X-Native-Token`, and password fields are never persisted into `executions`, `execution_events`, or `action_journal`.
4. **Rust-Mediated Desktop Relay:** For the desktop app, `apps/desktop/src-tauri` mediates all calls to `/api/v1/workflows` and `/api/v1/executions` using `X-Session-Token`, keeping credentials out of the React WebView while preserving the orchestrator's clean client-agnostic REST contract.

---

## 9. Phased Delivery Plan (Backend-First)

- **Phase 3A — SQLite + Flyway & Workflow Package Loader:**
  - Add `spring-boot-starter-jdbc`, `sqlite-jdbc`, `flyway-core`, WAL datasource config, and `V1__workflow_runtime_schema.sql`.
  - Implement pure-domain `WorkflowPackage` models, `WorkflowPackageLoader` + validator, `WorkflowRepository`, and `GET /api/v1/workflows`.
  - Add safe deterministic smoke package `workflows/folder-audit/workflow.json`.
- **Phase 3B — Durable State Machine, Step Runner, Approvals & Journaling:**
  - Implement `ExecutionRepository`, persistent `ExecutionEventRepository` (migrating `ExecutionEventHub` to SQLite-backed persistence), `ApprovalRepository`, and `ActionJournalRepository`.
  - Implement `WorkflowRuntimeService` (`TOOL`, `CONDITION`, `APPROVAL`, `VERIFY`, reserved `LLM`), `TemplateResolver`, `ExecutionRecoveryService`, and `/api/v1/executions/**` controller + service layer.
- **Phase 3C — End-to-End Backend + Rust Integration Verification:**
  - Run automated end-to-end integration tests wiring `WorkflowRuntimeService` -> `DesktopExecutionEngine` -> live loopback Rust Axum server -> scoped filesystem (`workflows/folder-audit`), verifying approval suspend/resume, pause/resume, cancel, event replay (`afterSequence`), action journal persistence, and simulated JVM restart recovery.

---

## 10. Acceptance Criteria & Verification Plan

### Automated Tests (`./mvnw test`)
1. **Migration, Tenancy & Index Tests:** Flyway applies `V1__workflow_runtime_schema.sql` cleanly on a fresh SQLite DB, enables `WAL` + `foreign_keys`, seeds the `'default'` profile, enforces cross-profile isolation (Profile B cannot read, pause, approve, or replay events for Profile A's executions), and `EXPLAIN QUERY PLAN` confirms core queries hit the designed composite/partial indexes.
2. **Workflow Loader & Validator Tests:** Valid `workflow.json` loads and indexes; malformed manifests (missing capability declaration, dangling `next` step, invalid semver, cycle) are cleanly rejected with clear diagnostics.
3. **State Machine & Approval Tests:** Execution progresses `QUEUED -> VALIDATING -> RUNNING -> AWAITING_APPROVAL`, suspends cleanly, resumes on `APPROVE` to `SUCCEEDED`, or transitions to `CANCELLED` on `REJECT`.
4. **Pause / Resume / Cancel Tests:** Cooperative pause checkpoints safely and resumes without re-running completed steps; cancellation terminates active/waiting runs cleanly.
5. **Crash Recovery Test:** An execution persisted in `RUNNING` state before startup is reconciled by `ExecutionRecoveryService` to `PAUSED` with an `EXECUTION_RECOVERED_PAUSED` event and can be resumed cleanly.
6. **Security & Policy Tests:** Invalid inputs fail in `VALIDATING`; undeclared capabilities or out-of-scope paths fail via `CapabilityPolicyValidator` (`403 POLICY_DENIED`); unauthenticated API requests return `401 UNAUTHORIZED`.
7. **Live Java ↔ Rust Smoke Workflow Test:** Executing `folder-audit` against a temporary scoped folder calls `native.fs.list@1` via `DesktopExecutionEngine`, pauses for approval, resumes, verifies entries via `VERIFY`, persists ordered events + journal in SQLite, and completes with `SUCCEEDED`.
