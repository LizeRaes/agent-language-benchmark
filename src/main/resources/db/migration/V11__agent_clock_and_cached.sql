ALTER TABLE runs ADD COLUMN live_cached_tokens INTEGER DEFAULT 0;
ALTER TABLE runs ADD COLUMN agent_started_at TEXT;
ALTER TABLE runs ADD COLUMN agent_ended_at TEXT;
