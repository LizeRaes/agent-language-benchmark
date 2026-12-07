ALTER TABLE runs ADD COLUMN archived INTEGER NOT NULL DEFAULT 0;
ALTER TABLE runs ADD COLUMN archived_at TEXT;
ALTER TABLE runs ADD COLUMN archive_comment TEXT;
ALTER TABLE runs ADD COLUMN invalid_reason TEXT;

UPDATE runs
SET status = 'invalid',
    success = NULL,
    failure_kind = 'invalid',
    failure_category = 'billing',
    invalid_reason = 'Credit balance is too low',
    error = 'Invalid run: Credit balance is too low'
WHERE lower(coalesce(error, '') || ' ' || coalesce(live_preview, '') || ' ' || coalesce(last_activity_note, ''))
      LIKE '%credit%';
