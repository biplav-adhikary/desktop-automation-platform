-- Milestone 3: Workflow Runtime, Local Profile Tenancy & Execution Journaling Schema
-- Designed for SQLite (WAL mode, foreign_keys=ON) with tenant-leading composite & partial indexes.

CREATE TABLE profiles (
    id TEXT PRIMARY KEY,
    display_name TEXT NOT NULL,
    is_default INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0, 1)),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

-- Guarantees at most one default profile at the database level.
CREATE UNIQUE INDEX idx_profiles_single_default
    ON profiles (is_default)
    WHERE is_default = 1;

-- Seed default local profile so single-user MVP works seamlessly with tenant-scoped queries.
INSERT INTO profiles (id, display_name, is_default, created_at, updated_at)
VALUES ('default', 'Default Profile', 1, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'), strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));

CREATE TABLE workflow_packages (
    id TEXT NOT NULL,
    version TEXT NOT NULL,
    owner_profile_id TEXT REFERENCES profiles (id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    description TEXT NOT NULL,
    category TEXT NOT NULL,
    execution_mode TEXT NOT NULL,
    connectivity TEXT NOT NULL,
    reversibility TEXT NOT NULL,
    manifest_json TEXT NOT NULL,
    checksum TEXT NOT NULL,
    source_path TEXT NOT NULL,
    loaded_at TEXT NOT NULL,
    PRIMARY KEY (id, version)
);

CREATE INDEX idx_workflow_packages_owner_cat
    ON workflow_packages (owner_profile_id, category, id);

CREATE TABLE executions (
    id TEXT PRIMARY KEY,
    profile_id TEXT NOT NULL DEFAULT 'default' REFERENCES profiles (id) ON DELETE RESTRICT,
    workflow_id TEXT NOT NULL,
    workflow_version TEXT NOT NULL,
    state TEXT NOT NULL,
    inputs_json TEXT NOT NULL,
    scope_json TEXT NOT NULL,
    allow_visual_control INTEGER NOT NULL DEFAULT 0 CHECK (allow_visual_control IN (0, 1)),
    current_step_id TEXT,
    checkpoint_json TEXT NOT NULL,
    summary_json TEXT,
    error_json TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    completed_at TEXT
);

CREATE INDEX idx_executions_profile_created
    ON executions (profile_id, created_at DESC);

CREATE INDEX idx_executions_profile_state_created
    ON executions (profile_id, state, created_at DESC);

CREATE INDEX idx_executions_profile_wf_created
    ON executions (profile_id, workflow_id, created_at DESC);

-- Partial index keeps startup crash recovery fast and avoids temp B-tree sorting regardless of history size.
CREATE INDEX idx_executions_active_recovery
    ON executions (updated_at)
    WHERE state IN ('RUNNING', 'VALIDATING');

CREATE TABLE execution_events (
    sequence INTEGER PRIMARY KEY AUTOINCREMENT,
    profile_id TEXT NOT NULL DEFAULT 'default' REFERENCES profiles (id) ON DELETE RESTRICT,
    execution_id TEXT NOT NULL REFERENCES executions (id) ON DELETE CASCADE,
    state TEXT NOT NULL,
    type TEXT NOT NULL,
    message TEXT NOT NULL,
    step_id TEXT,
    payload_json TEXT NOT NULL,
    created_at TEXT NOT NULL
);

CREATE INDEX idx_execution_events_profile_exec_seq
    ON execution_events (profile_id, execution_id, sequence);

CREATE TABLE execution_approvals (
    id TEXT PRIMARY KEY,
    profile_id TEXT NOT NULL DEFAULT 'default' REFERENCES profiles (id) ON DELETE RESTRICT,
    execution_id TEXT NOT NULL REFERENCES executions (id) ON DELETE CASCADE,
    step_id TEXT NOT NULL,
    status TEXT NOT NULL,
    prompt TEXT NOT NULL,
    impact_json TEXT NOT NULL,
    decision_note TEXT,
    created_at TEXT NOT NULL,
    decided_at TEXT
);

CREATE INDEX idx_approvals_profile_pending
    ON execution_approvals (profile_id, created_at)
    WHERE status = 'PENDING';

CREATE INDEX idx_approvals_profile_exec
    ON execution_approvals (profile_id, execution_id, created_at);

CREATE TABLE action_journal (
    id TEXT PRIMARY KEY,
    profile_id TEXT NOT NULL DEFAULT 'default' REFERENCES profiles (id) ON DELETE RESTRICT,
    execution_id TEXT NOT NULL REFERENCES executions (id) ON DELETE CASCADE,
    step_id TEXT NOT NULL,
    capability_id TEXT NOT NULL,
    effect_class TEXT NOT NULL,
    reversibility TEXT NOT NULL,
    request_summary_json TEXT NOT NULL,
    evidence_json TEXT,
    compensation_json TEXT,
    status TEXT NOT NULL,
    created_at TEXT NOT NULL
);

CREATE INDEX idx_action_journal_profile_exec_created
    ON action_journal (profile_id, execution_id, created_at);

CREATE INDEX idx_action_journal_compensatable
    ON action_journal (profile_id, execution_id, created_at DESC)
    WHERE status = 'RECORDED' AND reversibility IN ('REVERSIBLE', 'COMPENSATABLE');
