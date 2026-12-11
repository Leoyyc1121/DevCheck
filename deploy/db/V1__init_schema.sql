-- DevCheck V1 initial relational schema (PostgreSQL 16+, idempotent)
-- Covers all 11 domain aggregates in docs/design.md plus migration tracking.

CREATE TABLE IF NOT EXISTS schema_migrations (
    version VARCHAR(128) PRIMARY KEY,
    checksum VARCHAR(64) NOT NULL,
    applied_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS projects (
    id VARCHAR(128) PRIMARY KEY,
    name VARCHAR(512) NOT NULL,
    latest_snapshot_id VARCHAR(128),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS acceptance_criteria (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    stable_id VARCHAR(128) NOT NULL,
    revision INTEGER NOT NULL CHECK (revision >= 1),
    text TEXT NOT NULL,
    selected_files_json TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_criteria_project_stable_rev UNIQUE (project_id, stable_id, revision)
);

CREATE INDEX IF NOT EXISTS idx_criteria_project_stable_rev
    ON acceptance_criteria (project_id, stable_id, revision DESC);

CREATE TABLE IF NOT EXISTS source_snapshots (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    manifest_json TEXT NOT NULL,
    content_hashes_sha256 VARCHAR(64) NOT NULL,
    selected_chunks_json TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_snapshots_project_created
    ON source_snapshots (project_id, created_at DESC);

CREATE TABLE IF NOT EXISTS test_drafts (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    job_id VARCHAR(128),
    snapshot_id VARCHAR(128) NOT NULL REFERENCES source_snapshots(id),
    ac_id VARCHAR(128) NOT NULL,
    ac_revision INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    relative_test_path VARCHAR(1024) NOT NULL,
    code TEXT NOT NULL,
    draft_hash VARCHAR(64) NOT NULL,
    source_refs_json TEXT NOT NULL,
    model_name VARCHAR(256),
    provenance_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_drafts_criterion FOREIGN KEY (project_id, ac_id, ac_revision)
        REFERENCES acceptance_criteria(project_id, stable_id, revision)
);

CREATE INDEX IF NOT EXISTS idx_drafts_project_snapshot_ac
    ON test_drafts (project_id, snapshot_id, ac_id, ac_revision);

CREATE TABLE IF NOT EXISTS change_reports (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    job_id VARCHAR(128),
    baseline_commit_sha VARCHAR(40) NOT NULL,
    working_tree_snapshot_id VARCHAR(128) NOT NULL,
    changes_json TEXT NOT NULL,
    impacts_json TEXT NOT NULL,
    suggested_checks_json TEXT NOT NULL,
    source_refs_json TEXT NOT NULL,
    model_name VARCHAR(256),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_change_reports_project_filters
    ON change_reports (project_id, baseline_commit_sha, working_tree_snapshot_id);

CREATE TABLE IF NOT EXISTS analysis_jobs (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    job_type VARCHAR(32) NOT NULL,
    idempotency_key VARCHAR(256) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    request_payload_json TEXT NOT NULL,
    status VARCHAR(32) NOT NULL,
    draft_id VARCHAR(128) REFERENCES test_drafts(id),
    change_report_id VARCHAR(128) REFERENCES change_reports(id),
    error_code VARCHAR(64),
    error_message TEXT,
    error_request_id VARCHAR(128),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE,
    deadline_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_jobs_project_type_idem UNIQUE (project_id, job_type, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_jobs_status
    ON analysis_jobs (status);

CREATE TABLE IF NOT EXISTS acceptance_mappings (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    ac_id VARCHAR(128) NOT NULL,
    ac_revision INTEGER NOT NULL,
    required_testcase_keys_json TEXT NOT NULL,
    reviewer VARCHAR(256) NOT NULL,
    reviewed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_mappings_project_ac_rev UNIQUE (project_id, ac_id, ac_revision),
    CONSTRAINT fk_mappings_criterion FOREIGN KEY (project_id, ac_id, ac_revision)
        REFERENCES acceptance_criteria(project_id, stable_id, revision)
);

CREATE TABLE IF NOT EXISTS test_runs (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    snapshot_id VARCHAR(128) NOT NULL REFERENCES source_snapshots(id),
    test_suite_hash VARCHAR(64) NOT NULL,
    source_hash_before VARCHAR(64) NOT NULL,
    source_hash_after VARCHAR(64) NOT NULL,
    test_hash_before VARCHAR(64) NOT NULL,
    test_hash_after VARCHAR(64) NOT NULL,
    complete BOOLEAN NOT NULL,
    exit_code INTEGER NOT NULL,
    run_status VARCHAR(32) NOT NULL,
    criteria_refs_json TEXT NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE,
    ended_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_test_runs_project_snapshot
    ON test_runs (project_id, snapshot_id);

CREATE TABLE IF NOT EXISTS test_evidences (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    run_id VARCHAR(128) NOT NULL REFERENCES test_runs(id),
    relative_report_path VARCHAR(1024) NOT NULL,
    report_hash VARCHAR(64) NOT NULL,
    testcase_key VARCHAR(512),
    raw_xml TEXT NOT NULL,
    parse_status VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_test_evidences_run
    ON test_evidences (run_id);

CREATE TABLE IF NOT EXISTS acceptance_reports (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    run_id VARCHAR(128) NOT NULL REFERENCES test_runs(id),
    snapshot_id VARCHAR(128) NOT NULL REFERENCES source_snapshots(id),
    ac_id VARCHAR(128) NOT NULL,
    ac_revision INTEGER NOT NULL,
    deterministic_status VARCHAR(32) NOT NULL,
    reason_codes_json TEXT NOT NULL,
    evidence_ids_json TEXT NOT NULL,
    explanation TEXT NOT NULL,
    explanation_validation_status VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_acc_report_run_ac UNIQUE (project_id, run_id, ac_id, ac_revision),
    CONSTRAINT fk_acc_report_criterion FOREIGN KEY (project_id, ac_id, ac_revision)
        REFERENCES acceptance_criteria(project_id, stable_id, revision)
);

CREATE INDEX IF NOT EXISTS idx_acc_reports_project_filters
    ON acceptance_reports (project_id, run_id, snapshot_id, ac_id, ac_revision);

CREATE TABLE IF NOT EXISTS audit_events (
    id VARCHAR(128) PRIMARY KEY,
    project_id VARCHAR(128) NOT NULL REFERENCES projects(id),
    job_id VARCHAR(128),
    action VARCHAR(128) NOT NULL,
    sanitized_outcome TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_audit_events_project_job
    ON audit_events (project_id, job_id);
