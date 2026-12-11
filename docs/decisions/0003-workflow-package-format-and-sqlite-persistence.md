# ADR-0003: Workflow Package Format, SQLite Persistence, and Client-Agnostic Runtime API

- **Status:** Accepted
- **Date:** 2026-12-11
- **Related Spec:** [0002-workflow-runtime-and-persistence.md](../../specs/features/0002-workflow-runtime-and-persistence.md)
- **Context:** Milestone 3 introduces durable workflow execution, package discovery, approval gates, execution journaling, and crash recovery in `services/orchestrator`. Per `AGENTS.md` §4–§5, workflow definitions must stay independent of UI frameworks and LLM providers, the orchestrator must be usable by multiple client types (desktop Tauri UI today, CLI or mobile companion apps in the future), and persistence must remain local-first via SQLite.

---

## Decisions

### 1. Declarative JSON Workflow Packages (`workflows/<id>/workflow.json`)
- First-party workflows are packaged as versioned directories containing a declarative `workflow.json` manifest using built-in runtime primitives (`TOOL`, `CONDITION`, `APPROVAL`, `VERIFY`, plus reserved `LLM`).
- **Why JSON over YAML:** Zero extra parser dependencies (Jackson 3 is already present in Spring Boot 4.2.0), native compatibility with TypeScript/React/mobile JSON consumers, and straightforward JSON Schema validation.
- **Trust Boundary:** Arbitrary executable third-party plugins remain out of scope for MVP; all actions execute exclusively through validated, registered capabilities.

### 2. SQLite Persistence via Spring JDBC (`JdbcClient`) + `sqlite-jdbc` + Flyway
- Use `spring-boot-starter-jdbc` (`JdbcClient` + `DataSourceTransactionManager`), `org.xerial:sqlite-jdbc`, and `org.flywaydb:flyway-core` with versioned SQL migrations (`V1__workflow_runtime_schema.sql`).
- Configure SQLite connections with `PRAGMA journal_mode=WAL`, `PRAGMA foreign_keys=ON`, and `PRAGMA busy_timeout=5000`.
- **Trade-offs vs. JPA / Hibernate:** Avoids Hibernate 7 / SQLite dialect quirks on Spring Boot 4.x, keeps workflow and execution domain `record`s cleanly decoupled from ORM annotations (`AGENTS.md` §5), preserves fast local JVM startup (<1s), and gives explicit control over atomic checkpoint + event transactions.

### 3. Client-Agnostic Orchestrator API & Rust-Mediated Desktop Relay
- `services/orchestrator` exposes clean, UI-independent REST APIs (`/api/v1/workflows`, `/api/v1/executions`, cursor-based event replay via `afterSequence`, approvals, pause/resume/cancel, and action journal).
- Workflow `inputSchema` declares semantic input types (`DIRECTORY`, `FILE`, `TEXT`, `BOOLEAN`, etc.) rather than UI-framework components, allowing desktop, CLI, or future mobile clients to share the exact same orchestrator backend.
- For the desktop application, `apps/desktop/src-tauri` continues to mediate requests and event relaying with `X-Session-Token` kept strictly inside Rust (consistent with [ADR-0001](./0001-local-backend-lifecycle-and-ipc.md)).

### 4. Crash-Safe Checkpointing & Reconciliation
- State transitions and ordered `execution_events` are persisted atomically in SQLite before advancing steps.
- On startup, any execution left `RUNNING` from a prior crashed JVM is reconciled to `PAUSED` at its last committed checkpoint (emitting `EXECUTION_RECOVERED_PAUSED`) rather than automatically re-executing potentially non-idempotent steps.

### 5. Early Local Profile Tenancy & Access-Pattern Indexing
- Introduce a `profiles` table (seeded with `'default'`) and mandatory `profile_id` foreign keys across `executions`, `execution_events`, `execution_approvals`, and `action_journal` (plus optional `owner_profile_id` on `workflow_packages`), with optional `X-Profile-Id` request resolution defaulting to `'default'`.
- **Why now:** Retrofitting tenant columns and composite primary/secondary indexes onto an existing SQLite database later requires costly table rebuilds (`CREATE TABLE ... INSERT SELECT ... DROP`). Adding `profile_id` early costs minimal complexity while keeping single-user MVP UX unchanged.
- **Indexing:** Use `profile_id`-leading composite indexes aligned to exact sort/filter clauses (`(profile_id, created_at DESC)`, `(profile_id, execution_id, sequence)`) plus SQLite **partial indexes** for hot operational subsets (`PENDING` approvals, non-terminal executions, compensatable journal entries).
