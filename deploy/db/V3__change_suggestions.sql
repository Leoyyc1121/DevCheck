-- Preserve pre-0.3 reports. NULL indicates an unrecorded historical state.
ALTER TABLE change_reports ADD COLUMN IF NOT EXISTS suggestion_status VARCHAR(32);
ALTER TABLE change_reports ADD COLUMN IF NOT EXISTS suggestion_reason VARCHAR(128);
