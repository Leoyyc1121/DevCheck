-- Preserve existing mappings as version 1. Older reports have unknown (NULL) bindings.
ALTER TABLE acceptance_mappings ADD COLUMN IF NOT EXISTS mapping_version INTEGER DEFAULT 1 NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_mapping_version
    ON acceptance_mappings (project_id, ac_id, ac_revision, mapping_version);
-- H2 may reuse the old unique index for this foreign key. Rebind it to the versioned index.
ALTER TABLE acceptance_mappings DROP CONSTRAINT IF EXISTS fk_mappings_criterion;
ALTER TABLE acceptance_mappings DROP CONSTRAINT IF EXISTS uq_mappings_project_ac_rev;
ALTER TABLE acceptance_mappings ADD CONSTRAINT fk_mappings_criterion
    FOREIGN KEY (project_id, ac_id, ac_revision) REFERENCES acceptance_criteria(project_id, stable_id, revision);
ALTER TABLE acceptance_reports ADD COLUMN IF NOT EXISTS mapping_version INTEGER;
