ALTER TABLE runs ADD COLUMN run_number INTEGER;

UPDATE runs
SET run_number = (
    SELECT COUNT(*)
    FROM runs AS earlier
    WHERE earlier.created_at < runs.created_at
       OR (earlier.created_at = runs.created_at AND earlier.id <= runs.id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_runs_number ON runs(run_number);
