# Milestone 3: Workflow Runtime, SQLite Persistence & Early Tenancy

## What We Built
A durable, crash-safe workflow runtime inside `services/orchestrator`:
- Declarative JSON workflow packages (`workflows/<id>/workflow.json`)
- 10-state execution lifecycle with human-in-the-loop approval gates
- Atomic SQLite checkpointing, ordered event replay (`afterSequence`), and action journaling
- Local profile tenancy (`profiles` table + `profile_id` everywhere)

## Problems We Tackled & How We Solved Them

### 1. JPA / Hibernate vs. Spring JDBC (`JdbcClient`) + Flyway for SQLite
- **Problem:** Hibernate on SQLite often hits dialect quirks, forces ORM annotations onto clean domain objects, and hurts startup time and GraalVM AOT compatibility.
- **Solution:** Used **Spring JDBC (`JdbcClient`) + `sqlite-jdbc` + Flyway** with `PRAGMA journal_mode=WAL`, `foreign_keys=ON`, `busy_timeout=5000`, and a Hikari pool size of `1` (matching SQLite's single-writer model). Domain types stay pure Java `record`s.

### 2. Should Rust and Java have two separate databases?
- **Problem:** It was tempting to wonder if profiles/settings belonged in a Rust DB while executions lived in a Java DB.
- **Solution:** Kept **one single-owner SQLite database in Java** (`orchestrator.db`) so SQL foreign keys, atomic transactions, and future non-Tauri clients (CLI/mobile) work without cross-process state sync. Rust stays a thin OS execution adapter (holding only OS-coupled things like Keychain secrets).

### 3. Designing for future multi-profile support without over-engineering MVP
- **Problem:** Retrofitting a tenant column (`profile_id`) and composite indexes onto an existing SQLite database later requires expensive full-table rebuilds.
- **Solution:** Added a lightweight `profiles` table (seeded with `'default'`), mandatory `profile_id` foreign keys, **`profile_id`-leading composite indexes**, and **SQLite partial indexes** (`WHERE status = 'PENDING'`, `WHERE state IN ('RUNNING', 'VALIDATING')`) so startup crash recovery and pending approval queries stay instant regardless of history size.

### 4. Crash recovery without dangerous auto-re-execution
- **Problem:** If the backend crashes mid-workflow, blindly re-running the step on reboot could duplicate a non-idempotent side effect.
- **Solution:** On startup, `ExecutionRecoveryService` reconciles any `RUNNING` execution to `PAUSED` at its last committed checkpoint so the user can inspect and safely resume or cancel.

## Key Takeaways
- **One database owner per bounded service** preserves ACID guarantees and avoids "distributed monolith" sync bugs.
- **Early tenancy + access-pattern indexing** costs almost nothing up front and prevents painful migrations later.
