# Milestone 4: Smart Deterministic Organizer, Preview & Fault-Tolerant Rollback

## What We Built
Our first real end-to-end deterministic workflow (`workspace-organizer`) that classifies and organizes messy folders with **zero AI calls**:
- Scoped native filesystem scanning, metadata inspection, and SHA-256 duplicate hashing in Rust
- Multi-signal deterministic file tagger (extension + filename patterns + provenance + size/age + duplicates) with confidence scoring
- Interactive dry-run preview (`OrganizationPlan`) with optional user override for low-confidence files
- Fault-tolerant batch execution with Write-Ahead `action_journal` logging and conflict-safe one-click rollback (`RollbackService`)

## Problems We Tackled & How We Solved Them

### 1. Going beyond naive extension-only sorting without needing an LLM
- **Problem:** Sorting strictly by `.pdf` or `.png` puts tax returns, resumes, and memes in the same bucket.
- **Solution:** Built a **layered deterministic tagger**: extract multiple weighted signals per file (filename keywords, date/receipt/invoice/govt patterns, download provenance, screenshot patterns, SHA-256 exact duplicates), derive a category + confidence score (`HIGH` / `MEDIUM` / `LOW`), and let users optionally override only the `LOW`-confidence items without adding friction to the happy path.

### 2. Ensuring zero data loss if something fails halfway through moving files
- **Problem:** Moving 200 files can fail mid-batch (locked file, name collision, disk error, app crash). Without careful ordering, files could be overwritten or lost.
- **Solution:**
  - **Dry-run first:** Generate a complete `OrganizationPlan` and pause at an `APPROVAL` gate so the user sees the exact before/after folder tree before any file moves.
  - **Write-Ahead Journal:** Record each planned move in `action_journal` *before* mutating disk, then update it with the actual source/destination + conflict-safe rename resolution.
  - **Conflict-Safe Rollback:** `RollbackService` replays journaled moves in reverse (`COMPENSATING` state), refusing to clobber newly created files if a path was occupied since the run.

### 3. Designing the preview + apply + rollback pipeline to be reused by future AI workflows
- **Problem:** Milestone 6 (`Smart Document Organizer` — Hybrid AI) needs the exact same tree preview, approval, safe move execution, and rollback.
- **Solution:** Decoupled **planning** (producing a generic `OrganizationPlan`) from **previewing, applying (`runtime.organization.apply_plan@1`), and rolling back**. Milestone 6 can plug AI classification into the exact same backend apply/rollback engine and UI preview component.

## Key Takeaways
- **Separate "decide what to do" from "safely execute & undo it."** That seam lets deterministic and AI workflows share the same rock-solid safety net.
- **Never mutate user files without a dry-run preview and a Write-Ahead Journal.**
