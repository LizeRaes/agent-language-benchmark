CREATE TABLE IF NOT EXISTS perf_sessions (
    id TEXT PRIMARY KEY,
    run_id TEXT NOT NULL,
    created_at TEXT NOT NULL,
    finished_at TEXT,
    status TEXT NOT NULL,
    settings_json TEXT NOT NULL,
    tracks TEXT,
    error TEXT,
    stdout_path TEXT,
    FOREIGN KEY (run_id) REFERENCES runs(id)
);

CREATE INDEX IF NOT EXISTS idx_perf_sessions_run ON perf_sessions(run_id, created_at);

CREATE TABLE IF NOT EXISTS perf_metrics (
    session_id TEXT NOT NULL,
    name TEXT NOT NULL,
    value REAL,
    unit TEXT,
    n INTEGER,
    source TEXT NOT NULL,
    explanation TEXT,
    PRIMARY KEY (session_id, name),
    FOREIGN KEY (session_id) REFERENCES perf_sessions(id)
);
