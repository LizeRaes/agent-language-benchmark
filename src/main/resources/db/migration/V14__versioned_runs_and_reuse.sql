CREATE TABLE experiment_reused_runs (
    experiment_id TEXT NOT NULL REFERENCES experiments(id) ON DELETE CASCADE,
    run_id TEXT NOT NULL REFERENCES runs(id) ON DELETE CASCADE,
    PRIMARY KEY (experiment_id, run_id)
);

CREATE INDEX idx_experiment_reused_runs_run ON experiment_reused_runs(run_id);

WITH legacy AS (
    SELECT id, task_id, category, agent, model, tooling_profile, attempt_number, skill_name,
           task_family, task_version, skill_id,
           CASE WHEN instr(language, '+') > 0 THEN substr(language, 1, instr(language, '+') - 1) ELSE language END AS base_language,
           CASE WHEN instr(language, '+') > 0 THEN substr(language, instr(language, '+') + 1) END AS variant_skill,
           CASE WHEN json_valid(config_json) AND substr(ltrim(config_json), 1, 1) = '{' THEN config_json ELSE '{}' END AS original
    FROM runs
), recovered AS (
    SELECT *,
           coalesce(task_family, json_extract(original, '$.taskFamily')) AS recovered_family,
           coalesce(task_version, json_extract(original, '$.taskVersion')) AS recovered_version,
           coalesce(skill_id, json_extract(original, '$.skillId'), variant_skill) AS recovered_skill
    FROM legacy
)
UPDATE runs AS r
SET config_json = json_set(
        original, '$.schemaVersion', 1, '$.historical', json('true'),
        '$.taskId', recovered.task_id,
        '$.taskFamily', recovered_family,
        '$.taskVersion', recovered_version,
        '$.category', recovered.category,
        '$.language', base_language,
        '$.skillId', CASE WHEN lower(recovered_skill) NOT IN ('', 'without') THEN recovered_skill END,
        '$.skillState', CASE
            WHEN lower(recovered_skill) IN ('', 'without') OR json_type(original, '$.skillId') = 'null' THEN 'disabled'
            WHEN recovered_skill IS NOT NULL THEN 'recorded'
            ELSE 'unknown'
        END,
        '$.agent', recovered.agent,
        '$.model', coalesce(json_extract(original, '$.model'), recovered.model),
        '$.toolingProfile', recovered.tooling_profile,
        '$.attemptNumber', recovered.attempt_number
    ),
    language = base_language,
    skill_id = CASE WHEN lower(recovered_skill) NOT IN ('', 'without') THEN recovered_skill END,
    task_family = recovered_family,
    task_version = recovered_version
FROM recovered
WHERE r.id = recovered.id;
