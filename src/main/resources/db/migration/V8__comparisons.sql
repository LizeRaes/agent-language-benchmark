CREATE TABLE IF NOT EXISTS comparisons (
    id TEXT PRIMARY KEY,
    batch_id TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    name TEXT,
    description TEXT,
    summary TEXT,
    request_json TEXT,
    FOREIGN KEY (batch_id) REFERENCES experiments(id)
);

CREATE TABLE IF NOT EXISTS comparison_runs (
    comparison_id TEXT NOT NULL,
    run_id TEXT NOT NULL,
    PRIMARY KEY (comparison_id, run_id),
    FOREIGN KEY (comparison_id) REFERENCES comparisons(id),
    FOREIGN KEY (run_id) REFERENCES runs(id)
);

CREATE INDEX IF NOT EXISTS idx_comparisons_batch ON comparisons(batch_id);
CREATE INDEX IF NOT EXISTS idx_comparison_runs_run ON comparison_runs(run_id);

INSERT INTO comparisons(id, batch_id, created_at, updated_at, name, description, summary, request_json)
SELECT id, id, created_at, updated_at, name, description, summary, request_json
FROM experiments
WHERE id NOT IN (SELECT id FROM comparisons);

INSERT INTO comparison_runs(comparison_id, run_id)
SELECT r.experiment_id, r.id
FROM runs r
WHERE r.experiment_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM comparison_runs cr
      WHERE cr.comparison_id = r.experiment_id AND cr.run_id = r.id
  );
