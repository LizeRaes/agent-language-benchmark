ALTER TABLE experiments ADD COLUMN batch_number INTEGER;
ALTER TABLE runs ADD COLUMN batch_run_number INTEGER;

UPDATE experiments
SET batch_number = (
    SELECT COUNT(*)
    FROM experiments AS earlier
    WHERE earlier.created_at < experiments.created_at
       OR (earlier.created_at = experiments.created_at AND earlier.id <= experiments.id)
);

UPDATE runs
SET batch_run_number = (
    SELECT COUNT(*)
    FROM runs AS earlier
    WHERE (earlier.experiment_id = runs.experiment_id
           OR (earlier.experiment_id IS NULL AND runs.experiment_id IS NULL))
      AND (
          earlier.created_at < runs.created_at
          OR (earlier.created_at = runs.created_at AND earlier.id <= runs.id)
      )
);

UPDATE experiments
SET name = 'Batch ' || batch_number
WHERE name IS NULL
   OR trim(name) = ''
   OR name = 'Untitled comparison'
   OR (summary IS NOT NULL AND name = summary AND (name LIKE '% · %' OR name LIKE '% runs each'));

CREATE UNIQUE INDEX IF NOT EXISTS idx_experiments_batch_number ON experiments(batch_number);
CREATE UNIQUE INDEX IF NOT EXISTS idx_runs_batch_run ON runs(experiment_id, batch_run_number);
