DELETE FROM comparison_runs
WHERE comparison_id IN (SELECT id FROM comparisons WHERE batch_id IS NOT NULL);

DELETE FROM comparisons WHERE batch_id IS NOT NULL;
