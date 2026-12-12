# User Guide

Welcome to **Desktop Automation Platform** — a local-first desktop app for running safe, reusable **Rule-Based** and **AI-Powered** workflows on your Mac.

---

## 1. First Run & Onboarding

When you launch the app for the first time, a quick 3-step welcome tour introduces:

1. **Workflow-First Automation** — How **Rule-Based** (zero-AI local routines) and **AI-Powered** (cloud or local Ollama) workflows work, plus 1-click Undo.
2. **Trust & Safety Boundaries** — Folder scoping, preview-before-apply approvals, and local privacy guarantees.
3. **System Readiness** — Live status of the local orchestrator engine and optional macOS desktop permissions.

You can skip the tour anytime or replay it later from **Settings → Replay Welcome Tour**.

> **Keyboard Shortcuts:** Press `⌘K` anywhere to open the **Command Palette** (jump to workflows, runs, Settings, or theme toggle), and `⌘\` to collapse/expand the sidebar.

---

## 2. Discovering & Filtering Workflows

The **Workflows** home screen organizes automations along two dimensions:

- **Engine Type Tabs:** `All` · `Rule-Based` · `AI-Powered`
- **Topic / Domain Filters:** `All Topics` · `Cleanup` · `Documents` · `Insights` *(additional topics like `Finance`, `Routines`, `Work`, `Research`, and `Health` appear automatically as matching workflows are added)*

Rule-Based workflows work immediately with zero AI configuration. AI-Powered workflows work with **Google Gemini**, **OpenAI**, or **100% offline Ollama**.

---

## 3. Setting Up AI Models & Named API Keys

Open **Settings → AI Model Providers & macOS Keychain**:

### Option A: Cloud Providers (Google Gemini / OpenAI)
1. Select **Google Gemini** (recommended free-tier model: **`Gemini 3.5 Flash-Lite`**) or **OpenAI**.
2. Click **Add API Key**, give it a memorable name (for example, `Personal Gemini Free` or `Work Paid`), paste your key, and save it directly to **macOS Keychain**.
   - You can save **multiple named keys** per provider, rename them inline, switch your persistent **Default** key in one click, or delete keys anytime.
3. Review and check the **Outbound Cloud Data Disclosure** consent box.
4. Click **Save & Activate**.

> **Switching Models Anytime:** After an API key is saved and disclosure is consented, changing the **Model** dropdown in Settings — or using the inline model switcher directly inside any AI workflow — immediately saves your selection to the local database without re-entering your key.

### Option B: 100% Offline Local AI (Ollama)
1. Install and start [Ollama](https://ollama.com/) locally (default `http://127.0.0.1:11434`) and pull a model (for example `ollama pull qwen2.5:7b`).
2. Select **Ollama (Local)** in Settings, pick your model (or enter a custom model ID), and click **Save & Activate**.
3. No API key, no cloud consent, and zero outbound network calls are required.

### How Touch ID Session Unlock Works
- The app **never** prompts for Keychain or Touch ID on startup or while browsing Settings.
- The first time you run a cloud AI workflow (or click **Test Connection**), macOS prompts once with **Touch ID** (or Apple Watch / login password).
- Your unlocked key stays in zeroized in-memory Rust cache for the current app session and is cleared immediately when you quit the app, click **Lock Now** in Settings, or delete any API key.

---

## 4. Built-In Workflows

### Smart Workspace Organizer (`Rule-Based` · `Cleanup`)
Organizes cluttered folders like `Downloads` or `Desktop` completely offline:
- Inspects filenames, magic-byte headers, text snippets, and macOS download provenance (`kMDItemWhereFroms` / screenshot flags).
- Isolates exact **SHA-256 duplicates** into `_Duplicates/` so identical copies aren't filed twice.
- Pauses at **Awaiting Approval** with an interactive preview tree where you can inspect moves, optionally override low-confidence files, and confirm.
- Optionally cleans up emptied source subfolders (safely ignoring `.DS_Store` / `Thumbs.db` while protecting real dotfiles like `.env`).
- Every move and folder cleanup can be reversed with **Undo All Changes**.

### AI Folder Organizer (`AI-Powered` · `Cleanup`)
Designs meaningful, custom folder hierarchies for messy workspaces while keeping sensitive files private:
- **Organization Goal (Optional):** Describe how you want things grouped (e.g., *"Group tax PDFs by year under Finance, keep client work in Projects, leave installers untouched"*), or leave blank for a clean default structure.
- **Local Privacy Shield (Always On):** Automatically detects source code and files containing API keys, credentials, or sensitive IDs — replacing them with anonymized placeholders before calling the AI, then mapping them back locally before execution.
- **Ignore Patterns (Optional):** Exclude files completely (e.g., `*.env, *.key, *secret*, draft_*`). Excluded files are listed transparently in the review stage and never sent to AI or moved.
- **Allow AI-Based Renaming (Opt-In):** Optionally let AI propose cleaner filenames while preserving original extensions and safely resolving collisions with `" 2"`, `" 3"` postfixes.
- **Conversational Plan Refinement:** Before approving, chat directly inside the preview panel (e.g., *"Merge Receipts and Invoices into Finance/Bills"* or *"Keep screenshots at the top level"*). Nothing touches your disk until you click **Approve & Apply**.
- **Bottom-Up Empty Subfolder Cleanup + 1-Click Undo:** Safely removes emptied source folders and records everything in the local rollback journal.

### AI Document & Screenshot Finder (`AI-Powered` · `Documents`)
Search a local folder in plain English:
- Extracts text locally from PDFs, `.docx`/Office docs, Markdown/text notes, and screenshots (using on-device **Apple Vision OCR**).
- Ranks the top matching files using your configured AI model and deterministically verifies every citation against real scanned files.
- Open matches directly in their default app or **Reveal in Finder** with one click.

### Folder Audit (`Rule-Based` · `Insights`)
Quickly inspects a selected folder and generates a clean breakdown of files, folders, sizes, and file-type distribution after optional confirmation.

---

## 5. Activity, Approvals & 1-Click Undo

Open **Activity** in the sidebar to monitor active runs, review pending plans, and inspect past executions:
- **Split View & Focus View:** Browse all runs on the left and details on the right, or click **Focus View** to expand a large organization preview full-width.
- **Approval Gate:** Any workflow that modifies files pauses at `Awaiting Approval` until you explicitly approve or reject.
- **1-Click Undo:** Completed reversible runs display an **Undo All Changes** button that replays recorded compensations in reverse order (recreating pruned folders before restoring moved/renamed files).
- **AI Rate-Limit & Outage Recovery:** If a cloud provider hits a free-tier rate limit (`429`) or temporary high-demand spike (`503`), the Activity view shows a friendly recovery card with a cooldown timer, an **inline model switcher** (e.g., switch straight to `Gemini 3.5 Flash-Lite`), a **1-click Retry** button, and a link to **Provider & Keys** (e.g., to switch to offline Ollama). None of your files are modified when an AI step fails.

---

## 6. System & Optional macOS Permissions

Open **System** in the sidebar to inspect:
- **Orchestrator Health:** Loopback endpoint (`127.0.0.1:<port>`), service version, and restart/health check controls.
- **macOS Desktop Permissions (Optional):**
  - **Accessibility APIs** and **Screen Recording** are only needed for future cross-app UI automation workflows — all file, document, and organizer workflows work without granting them.
  - Click **Settings** next to either permission to jump directly to the corresponding macOS **System Settings → Privacy & Security** pane.
- **Registered Native Capabilities:** Full transparent list of available native capabilities and their execution strategies.

---

## 9. Diagnostic Logging & Local Logs

By default, the desktop app stays quiet and writes **Warnings & Errors (`WARN`/`ERROR`) only** to rolling local log files:
- **macOS:** `~/Library/Logs/DesktopAutomationPlatform/` (`orchestrator.log`, `desktop-host.log`, and `orchestrator-stderr.log`)

When troubleshooting an issue or sharing a bug report, you can collect full **`INFO` & `DEBUG` logs live without restarting**:
- From the macOS menu bar: **Help → Collect Diagnostic Logs (Info & Debug)** (checkmarked toggle) and **Help → Open Logs Folder**.
- Or from **Settings → Diagnostic Logging**, which stays live-synced with the Help menu.

Your preference persists across restarts so startup issues can be captured too. API keys, tokens, and raw file contents are never written to logs.
