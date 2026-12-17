package io.github.lizeraes.alb.persistence;

import io.github.lizeraes.alb.domain.MetricValue;
import io.github.lizeraes.alb.security.SecretRedactor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class RunRepository {

    private final JdbcClient jdbc;

    public RunRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertExperiment(String id, String name, String summary, String description, String requestJson, int planned, int concurrency, int batchNumber) {
        insertExperiment(id, name, summary, description, requestJson, planned, concurrency, batchNumber, "user_launched");
    }

    public void insertExperiment(String id, String name, String summary, String description, String requestJson,
                                 int planned, int concurrency, int batchNumber, String launchOrigin) {
        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO experiments(id, created_at, updated_at, status, name, summary, description, request_json, planned_attempts, concurrency, batch_number, launch_origin)
                        VALUES (:id, :created, :updated, 'queued', :name, :summary, :description, :request, :planned, :concurrency, :batch_number, :launch_origin)
                        """)
                .param("id", id)
                .param("created", now.toString())
                .param("updated", now.toString())
                .param("name", SecretRedactor.redact(name))
                .param("summary", SecretRedactor.redact(summary))
                .param("description", SecretRedactor.redact(description))
                .param("request", SecretRedactor.redact(requestJson))
                .param("planned", planned)
                .param("concurrency", concurrency)
                .param("batch_number", batchNumber)
                .param("launch_origin", launchOrigin)
                .update();
    }

    public void updateExperimentStatus(String id, String status, String error) {
        updateExperimentStatus(id, status, error, false);
    }

    public void finishExperimentIfNotCancelled(String id, String status, String error) {
        updateExperimentStatus(id, status, error, true);
    }

    private void updateExperimentStatus(String id, String status, String error, boolean preserveCancellation) {
        jdbc.sql("""
                        UPDATE experiments SET status = :status, updated_at = :updated, error = :error,
                            started_at = COALESCE(started_at, :updated),
                            finished_at = CASE WHEN :status IN ('succeeded','failed','cancelled','timed_out') THEN :updated ELSE finished_at END
                        WHERE id = :id AND (:preserve_cancellation = 0 OR status <> 'cancelled')
                        """)
                .param("id", id)
                .param("preserve_cancellation", preserveCancellation ? 1 : 0)
                .param("status", status)
                .param("updated", Instant.now().toString())
                .param("error", SecretRedactor.redact(error))
                .update();
    }

    public void insertRun(Map<String, Object> fields) {
        Map<String, Object> safe = new LinkedHashMap<>(fields);
        for (String column : List.of("config_json", "environment_json", "prompt_text")) {
            if (safe.get(column) instanceof String text) {
                safe.put(column, SecretRedactor.redact(text));
            }
        }
        jdbc.sql("""
                        INSERT INTO runs(id, experiment_id, task_id, task_family, task_version, category, language, skill_id, skill_name, agent, model,
                                         tooling_profile, attempt_number, run_number, batch_run_number, status, created_at, config_json, environment_json,
                                         prompt_text, workspace_path)
                        VALUES (:id, :experiment_id, :task_id, :task_family, :task_version, :category, :language, :skill_id, :skill_name, :agent, :model,
                                :tooling_profile, :attempt_number, :run_number, :batch_run_number, :status, :created_at, :config_json, :environment_json,
                                :prompt_text, :workspace_path)
                        """)
                .params(safe)
                .update();
    }

    public int nextRunNumber() {
        return maxPlusOne("SELECT COALESCE(MAX(run_number), 0) AS n FROM runs");
    }

    public boolean agentHasSuccessfulRun(String agent) {
        if (!notBlank(agent)) {
            return false;
        }
        return !jdbc.sql("""
                        SELECT id
                        FROM runs
                        WHERE agent = :agent_id
                          AND COALESCE(archived, 0) = 0
                          AND status = 'succeeded'
                        LIMIT 1
                        """)
                .param("agent_id", agent)
                .query()
                .listOfRows()
                .isEmpty();
    }

    public int nextBatchNumber() {
        return maxPlusOne("SELECT COALESCE(MAX(batch_number), 0) AS n FROM experiments");
    }

    public int nextBatchRunNumber(String experimentId) {
        Map<String, Object> row = jdbc.sql("""
                        SELECT COALESCE(MAX(batch_run_number), 0) AS n
                        FROM runs
                        WHERE experiment_id = :experiment_id
                        """)
                .param("experiment_id", experimentId)
                .query()
                .singleRow();
        return asInt(row.get("n")) + 1;
    }

    public void updateRun(String id, Map<String, Object> fields) {
        StringBuilder sql = new StringBuilder("UPDATE runs SET ");
        boolean first = true;
        Map<String, Object> params = redactedFields(fields);
        params.put("id", id);
        for (String key : fields.keySet()) {
            if (!first) {
                sql.append(", ");
            }
            sql.append(key).append(" = :").append(key);
            first = false;
        }
        sql.append(" WHERE id = :id");
        jdbc.sql(sql.toString()).params(params).update();
    }

    public void replaceMetrics(String runId, List<MetricValue> metrics) {
        jdbc.sql("DELETE FROM metrics WHERE run_id = :id").param("id", runId).update();
        for (MetricValue metric : metrics) {
            jdbc.sql("""
                            INSERT INTO metrics(run_id, name, value, unit, source, explanation)
                            VALUES (:run_id, :name, :value, :unit, :source, :explanation)
                            """)
                    .param("run_id", runId)
                    .param("name", metric.name())
                    .param("value", metric.value())
                    .param("unit", metric.unit())
                    .param("source", metric.source().id())
                    .param("explanation", SecretRedactor.redact(metric.explanation()))
                    .update();
        }
    }

    public List<Map<String, Object>> historicalDiffArtifacts() {
        return jdbc.sql("""
                SELECT a.run_id, a.path FROM artifacts a
                JOIN runs r ON r.id = a.run_id
                JOIN metrics m ON m.run_id = r.id AND m.name = 'code.files_changed'
                WHERE a.kind = 'diff' AND r.finished_at IS NOT NULL
                  AND COALESCE(m.explanation, '') <> 'Source changes reconstructed from the stored patch'
                """).query().listOfRows();
    }

    public boolean correctDiffMetrics(String id, int added, int removed, int files) {
        Map<String, Object> counts = Map.of("id", id, "added", added, "removed", removed, "files", files);
        int updated = jdbc.sql("""
                UPDATE metrics
                SET value = CASE name WHEN 'code.lines_added' THEN :added
                                      WHEN 'code.lines_removed' THEN :removed ELSE :files END,
                    explanation = 'Source changes reconstructed from the stored patch'
                WHERE run_id = :id AND name IN ('code.files_changed', 'code.lines_added', 'code.lines_removed')
                """).params(counts).update();
        jdbc.sql("""
                UPDATE runs SET live_files_changed = :files, live_lines_added = :added, live_lines_removed = :removed
                WHERE id = :id
                """).params(counts).update();
        return updated > 0;
    }

    public void insertEvent(String runId, int seq, String type, String payload) {
        jdbc.sql("""
                        INSERT INTO events(run_id, seq, ts, type, payload_json)
                        VALUES (:run_id, :seq, :ts, :type, :payload)
                        """)
                .param("run_id", runId)
                .param("seq", seq)
                .param("ts", Instant.now().toString())
                .param("type", type)
                .param("payload", SecretRedactor.redact(payload))
                .update();
    }

    public void upsertArtifact(String runId, String kind, String path, String mediaType, long bytes, String sha256) {
        jdbc.sql("""
                        INSERT INTO artifacts(run_id, kind, path, media_type, bytes, sha256)
                        VALUES (:run_id, :kind, :path, :media_type, :bytes, :sha256)
                        ON CONFLICT(run_id, kind) DO UPDATE SET path = excluded.path, media_type = excluded.media_type,
                            bytes = excluded.bytes, sha256 = excluded.sha256
                        """)
                .param("run_id", runId)
                .param("kind", kind)
                .param("path", path)
                .param("media_type", mediaType)
                .param("bytes", bytes)
                .param("sha256", sha256)
                .update();
    }

    public Optional<Map<String, Object>> findExperiment(String id) {
        return firstRow(jdbc.sql("""
                        SELECT e.*,
                               COALESCE(c.run_count, 0) AS run_count,
                               COALESCE(c.successes, 0) AS successes,
                               COALESCE(c.completed, 0) AS completed,
                               COALESCE(c.active_runs, 0) AS active_runs,
                               COALESCE(c.invalid_runs, 0) AS invalid_runs,
                               COALESCE(c.archived_runs, 0) AS archived_runs
                        FROM experiments e
                        LEFT JOIN (
                            SELECT experiment_id,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 THEN 1 ELSE 0 END) AS run_count,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND success = 1 THEN 1 ELSE 0 END) AS successes,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status IN ('succeeded','failed') THEN 1 ELSE 0 END) AS completed,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status IN ('queued','preparing','agent_running','evaluating') THEN 1 ELSE 0 END) AS active_runs,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status = 'invalid' THEN 1 ELSE 0 END) AS invalid_runs,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 1 THEN 1 ELSE 0 END) AS archived_runs
                            FROM runs
                            GROUP BY experiment_id
                        ) c ON c.experiment_id = e.id
                        WHERE e.id = :id
                        """)
                .param("id", id)
                .query()
                .listOfRows());
    }

    public List<Map<String, Object>> listExperiments() {
        return jdbc.sql("""
                        SELECT e.*,
                               COALESCE(c.run_count, 0) AS run_count,
                               COALESCE(c.successes, 0) AS successes,
                               COALESCE(c.completed, 0) AS completed,
                               COALESCE(c.active_runs, 0) AS active_runs,
                               COALESCE(c.invalid_runs, 0) AS invalid_runs,
                               COALESCE(c.archived_runs, 0) AS archived_runs
                        FROM experiments e
                        LEFT JOIN (
                            SELECT experiment_id,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 THEN 1 ELSE 0 END) AS run_count,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND success = 1 THEN 1 ELSE 0 END) AS successes,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status IN ('succeeded','failed') THEN 1 ELSE 0 END) AS completed,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status IN ('queued','preparing','agent_running','evaluating') THEN 1 ELSE 0 END) AS active_runs,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status = 'invalid' THEN 1 ELSE 0 END) AS invalid_runs,
                                   SUM(CASE WHEN COALESCE(archived, 0) = 1 THEN 1 ELSE 0 END) AS archived_runs
                            FROM runs
                            GROUP BY experiment_id
                        ) c ON c.experiment_id = e.id
                        ORDER BY e.created_at DESC
                        """)
                .query()
                .listOfRows();
    }

    public List<Map<String, Object>> spendInputs() {
        return jdbc.sql("""
                SELECT r.experiment_id AS experiment_id,
                       r.id AS run_id,
                       r.task_id, r.category, r.agent, r.skill_id, r.config_json,
                       r.status, r.archived, r.created_at, r.started_at, r.finished_at,
                       r.agent_started_at, r.agent_ended_at, r.last_event_at,
                       CASE WHEN r.status IN ('cancelled', 'timed_out', 'paused') THEN (
                           SELECT ev.ts FROM events ev WHERE ev.run_id = r.id AND ev.type = 'cli' AND ev.ts IS NOT NULL
                           ORDER BY ev.seq DESC LIMIT 1
                       ) END AS last_cli_at,
                       COALESCE(NULLIF(r.model_snapshot, ''), NULLIF(r.model, '')) AS model,
                       (SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'cost.provider_reported_usd') AS reported_usd,
                       (SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'agent.active_ms') AS agent_active_ms,
                       (SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'agent.wall_clock_ms') AS agent_ms,
                       (SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'tokens.cache_creation') AS cache_creation,
                       (SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'tokens.reasoning') AS reasoning_tokens,
                       MAX(
                           COALESCE((SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'tokens.input' LIMIT 1), 0),
                           COALESCE(r.live_input_tokens, 0)
                       ) AS input_tokens,
                       MAX(
                           COALESCE((SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'tokens.output' LIMIT 1), 0),
                           COALESCE(r.live_output_tokens, 0)
                       ) AS output_tokens,
                       MAX(
                           COALESCE((SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'tokens.cache_read'), 0),
                           COALESCE((SELECT m.value FROM metrics m WHERE m.run_id = r.id AND m.name = 'tokens.cached'), 0),
                           COALESCE(r.live_cached_tokens, 0)
                       ) AS cached_tokens
                FROM runs r
                """).query().listOfRows();
    }

    public Optional<Map<String, Object>> findRun(String id) {
        return firstRow(jdbc.sql("""
                        SELECT r.*, e.batch_number, e.name AS experiment_name
                        FROM runs r
                        LEFT JOIN experiments e ON e.id = r.experiment_id
                        WHERE r.id = :id
                        """)
                .param("id", id)
                .query()
                .listOfRows());
    }

    public void addReusedRun(String experimentId, String runId) {
        jdbc.sql("""
                INSERT INTO experiment_reused_runs(experiment_id, run_id)
                VALUES (:experiment, :run)
                ON CONFLICT(experiment_id, run_id) DO NOTHING
                """).param("experiment", experimentId).param("run", runId).update();
    }

    public List<Map<String, Object>> reusedRuns(String experimentId) {
        return jdbc.sql("""
                SELECT r.*, e.batch_number, e.name AS experiment_name
                FROM experiment_reused_runs members
                JOIN runs r ON r.id = members.run_id
                LEFT JOIN experiments e ON e.id = r.experiment_id
                WHERE members.experiment_id = :experiment
                ORDER BY r.created_at DESC
                """).param("experiment", experimentId).query().listOfRows();
    }

    public List<Map<String, Object>> listRuns(String experimentId, String taskId, String language, String agent, String model, String category) {
        return listRuns(experimentId, taskId, language, agent, model, category, false, null);
    }

    public List<Map<String, Object>> listRuns(String experimentId, String taskId, String language, String agent, String model, String category, boolean includeArchived) {
        return listRuns(experimentId, taskId, language, agent, model, category, includeArchived, null);
    }

    public List<Map<String, Object>> listRuns(
            String experimentId,
            String taskId,
            String language,
            String agent,
            String model,
            String category,
            boolean includeArchived,
            String comparisonId
    ) {
        return listRuns(experimentId, taskId, language, agent, model, category, includeArchived, comparisonId, false);
    }

    public List<Map<String, Object>> listRuns(
            String experimentId, String taskId, String language, String agent, String model, String category,
            boolean includeArchived, String comparisonId, boolean includeReused
    ) {
        StringBuilder sql = new StringBuilder("""
                SELECT r.*, e.batch_number, e.name AS experiment_name, e.status AS batch_status
                FROM runs r
                LEFT JOIN experiments e ON e.id = r.experiment_id
                WHERE 1=1
                """);
        Map<String, Object> params = new LinkedHashMap<>();
        if (!includeArchived) {
            sql.append(" AND COALESCE(r.archived, 0) = 0");
        }
        if (notBlank(comparisonId)) {
            sql.append("""
                     AND r.id IN (
                        SELECT run_id FROM comparison_runs WHERE comparison_id = :comparison_id
                     )
                     AND ((r.status NOT IN ('queued', 'preparing', 'agent_running', 'evaluating', 'paused', 'running', 'skipped')
                           AND COALESCE(r.failure_category, '') <> 'never_started')
                          OR NOT EXISTS (
                              SELECT 1 FROM comparisons c WHERE c.id = :comparison_id
                              AND CASE WHEN json_valid(c.request_json)
                                       THEN json_extract(c.request_json, '$.design.finishedOnly') END = 1
                          ))
                    """);
            params.put("comparison_id", comparisonId);
        } else if (notBlank(experimentId)) {
            if (includeReused) {
                sql.append("""
                         AND (r.experiment_id = :experiment_id OR r.id IN (
                             SELECT run_id FROM experiment_reused_runs WHERE experiment_id = :experiment_id
                         ))
                        """);
            } else {
                sql.append(" AND r.experiment_id = :experiment_id");
            }
            params.put("experiment_id", experimentId);
        }
        if (notBlank(taskId)) {
            sql.append(" AND r.task_id = :task_id");
            params.put("task_id", taskId);
        }
        if (notBlank(language)) {
            String skill = language.contains("+") ? language.substring(language.indexOf('+') + 1) : "";
            String base = language.contains("+") ? language.substring(0, language.indexOf('+')) : language;
            sql.append(" AND r.language = :language");
            params.put("language", base);
            if (skill.isBlank()) {
                sql.append(" AND COALESCE(r.skill_id, '') = ''");
            } else {
                sql.append(" AND r.skill_id = :skill_id");
                params.put("skill_id", skill);
            }
        }
        if (notBlank(agent)) {
            sql.append(" AND r.agent = :agent");
            params.put("agent", agent);
        }
        if (notBlank(model)) {
            sql.append(" AND r.model = :model");
            params.put("model", model);
        }
        if (notBlank(category)) {
            sql.append(" AND r.category = :category");
            params.put("category", category);
        }
        sql.append(" ORDER BY r.created_at DESC");
        return jdbc.sql(sql.toString()).params(params).query().listOfRows();
    }

    public List<Map<String, Object>> metricsFor(String runId) {
        return jdbc.sql("SELECT * FROM metrics WHERE run_id = :id ORDER BY name")
                .param("id", runId)
                .query()
                .listOfRows();
    }

    public List<Map<String, Object>> eventsFor(String runId) {
        return jdbc.sql("SELECT * FROM events WHERE run_id = :id ORDER BY seq")
                .param("id", runId)
                .query()
                .listOfRows();
    }

    public List<Map<String, Object>> artifactsFor(String runId) {
        return jdbc.sql("SELECT * FROM artifacts WHERE run_id = :id ORDER BY kind")
                .param("id", runId)
                .query()
                .listOfRows();
    }

    public List<Map<String, Object>> allMetrics() {
        return jdbc.sql("SELECT * FROM metrics").query().listOfRows();
    }

    public List<Map<String, Object>> comparisonMetrics(String id) {
        return jdbc.sql("""
                WITH members AS (SELECT run_id FROM comparison_runs WHERE comparison_id = :id),
                runtime_sources AS (
                    SELECT s.run_id, s.id AS measurement_id, m.name, m.value
                    FROM members JOIN perf_sessions s ON s.run_id = members.run_id
                        JOIN perf_metrics m ON m.session_id = s.id
                    WHERE s.status = 'succeeded' AND m.value IS NOT NULL
                    UNION ALL
                    SELECT m.run_id, NULL, m.name, m.value
                    FROM members JOIN metrics m ON m.run_id = members.run_id
                    WHERE m.value IS NOT NULL AND NOT EXISTS (
                        SELECT 1 FROM perf_sessions s WHERE s.run_id = m.run_id
                    )
                ),
                per_measurement AS (
                    SELECT run_id, measurement_id,
                        CASE WHEN name LIKE 'runtime.%' THEN name
                             ELSE substr(name, instr(name, '.runtime.') + 1) END AS metric_name,
                        avg(value) AS value
                    FROM runtime_sources
                    WHERE name LIKE 'runtime.%' OR (name LIKE 'track.%' AND instr(name, '.runtime.') > 0)
                    GROUP BY run_id, measurement_id, metric_name
                )
                SELECT m.run_id, m.name, m.value FROM members JOIN metrics m ON m.run_id = members.run_id
                WHERE m.name NOT LIKE 'runtime.%' AND m.name NOT LIKE 'track.%'
                UNION ALL
                SELECT run_id, metric_name, avg(value) FROM per_measurement GROUP BY run_id, metric_name
                """).param("id", id).query().listOfRows();
    }

    public Map<String, Object> overview() {
        Map<String, Object> row = jdbc.sql("""
                        SELECT
                          SUM(CASE WHEN COALESCE(archived, 0) = 0 THEN 1 ELSE 0 END) AS total_runs,
                          SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status IN ('queued','preparing','agent_running','evaluating') THEN 1 ELSE 0 END) AS active_runs,
                          SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status IN ('preparing','agent_running','evaluating') THEN 1 ELSE 0 END) AS running_runs,
                          SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status = 'queued' THEN 1 ELSE 0 END) AS queued_runs,
                          SUM(CASE WHEN COALESCE(archived, 0) = 0 AND success = 1 THEN 1 ELSE 0 END) AS successes,
                          SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status IN ('succeeded','failed') THEN 1 ELSE 0 END) AS completed,
                          SUM(CASE WHEN COALESCE(archived, 0) = 0 AND status = 'invalid' THEN 1 ELSE 0 END) AS invalid_runs
                        FROM runs
                        """)
                .query()
                .singleRow();
        return row;
    }

    public List<String> activeExperimentIds() {
        return jdbc.sql("SELECT id FROM experiments WHERE status IN ('queued','running','paused')")
                .query(String.class)
                .list();
    }

    public List<Map<String, Object>> inFlightRuns() {
        return jdbc.sql("""
                        SELECT * FROM runs
                        WHERE status IN ('preparing', 'agent_running', 'evaluating')
                        ORDER BY created_at
                        """)
                .query()
                .listOfRows();
    }

    public int interruptInFlight(String error) {
        Instant now = Instant.now();
        return jdbc.sql("""
                        UPDATE runs
                        SET status = 'infrastructure_error',
                            failure_kind = 'infrastructure',
                            error = :error,
                            finished_at = :finished,
                            last_activity_note = :note
                        WHERE status IN ('preparing', 'agent_running', 'evaluating')
                        """)
                .param("error", SecretRedactor.redact(error))
                .param("finished", now.toString())
                .param("note", error)
                .update();
    }

    public List<Map<String, Object>> queuedRuns(String experimentId) {
        return jdbc.sql("SELECT * FROM runs WHERE experiment_id = :id AND status = 'queued' ORDER BY created_at")
                .param("id", experimentId)
                .query()
                .listOfRows();
    }

    public boolean prepareQueuedRun(String id) {
        return jdbc.sql("UPDATE runs SET status = 'preparing' WHERE id = :id AND status = 'queued'")
                .param("id", id).update() == 1;
    }

    public List<String> cancelPendingBatchRuns(String experimentId, String reason) {
        return jdbc.sql("""
                UPDATE runs
                SET status = 'cancelled', cancelled = 1, failure_kind = 'cancelled',
                    failure_category = CASE WHEN started_at IS NULL THEN 'never_started' ELSE 'cancelled' END,
                    error = :reason, last_activity_note = :reason, finished_at = :now
                WHERE experiment_id = :id AND status IN ('queued', 'paused')
                RETURNING id
                """).param("id", experimentId).param("reason", SecretRedactor.redact(reason))
                .param("now", Instant.now().toString()).query(String.class).list();
    }

    public boolean skipPendingRun(String id, String reason) {
        return jdbc.sql("""
                UPDATE runs SET status = 'skipped', failure_kind = 'skipped', failure_category = 'never_started',
                    error = :reason, success = NULL, finished_at = :now
                WHERE id = :id AND status IN ('queued', 'preparing')
                """).param("id", id).param("reason", SecretRedactor.redact(reason))
                .param("now", Instant.now().toString()).update() == 1;
    }

    public void updateExperimentMeta(String id, String name, String description) {
        jdbc.sql("""
                        UPDATE experiments
                        SET name = :name, description = :description, updated_at = :updated
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("name", SecretRedactor.redact(name))
                .param("description", SecretRedactor.redact(description))
                .param("updated", Instant.now().toString())
                .update();
    }

    public void assignRuns(String experimentId, List<String> runIds) {
        for (String runId : runIds) {
            Map<String, Object> existing = findRun(runId).orElse(null);
            if (existing != null && experimentId.equals(String.valueOf(existing.get("experiment_id")))
                    && asInt(existing.get("batch_run_number")) > 0) {
                continue;
            }
            jdbc.sql("""
                            UPDATE runs
                            SET experiment_id = :experiment_id, batch_run_number = :batch_run_number
                            WHERE id = :id
                            """)
                    .param("experiment_id", experimentId)
                    .param("batch_run_number", nextBatchRunNumber(experimentId))
                    .param("id", runId)
                    .update();
        }
        recountExperiment(experimentId);
    }

    public void recountExperiment(String experimentId) {
        jdbc.sql("""
                        UPDATE experiments SET planned_attempts = (
                            SELECT COUNT(*) FROM runs WHERE experiment_id = :id AND COALESCE(archived, 0) = 0
                        ), updated_at = :updated
                        WHERE id = :id
                        """)
                .param("id", experimentId)
                .param("updated", Instant.now().toString())
                .update();
    }

    public void archiveRuns(List<String> runIds, String comment) {
        Instant now = Instant.now();
        for (String runId : runIds) {
            jdbc.sql("""
                            UPDATE runs SET archived = 1, archived_at = :ts, archive_comment = :comment
                            WHERE id = :id
                            """)
                    .param("id", runId)
                    .param("ts", now.toString())
                    .param("comment", SecretRedactor.redact(comment))
                    .update();
        }
    }

    public void unarchiveRun(String runId) {
        jdbc.sql("UPDATE runs SET archived = 0, archived_at = NULL, archive_comment = NULL WHERE id = :id")
                .param("id", runId)
                .update();
    }

    public void insertComparison(String id, String batchId, String name, String description, String summary, String requestJson) {
        Instant now = Instant.now();
        jdbc.sql("""
                        INSERT INTO comparisons(id, batch_id, created_at, updated_at, name, description, summary, request_json)
                        VALUES (:id, :batch_id, :created, :updated, :name, :description, :summary, :request)
                        """)
                .param("id", id)
                .param("batch_id", batchId)
                .param("created", now.toString())
                .param("updated", now.toString())
                .param("name", SecretRedactor.redact(name))
                .param("description", SecretRedactor.redact(description))
                .param("summary", SecretRedactor.redact(summary))
                .param("request", SecretRedactor.redact(requestJson))
                .update();
    }

    public void addExperimentRunsToComparison(String comparisonId, String experimentId) {
        jdbc.sql("""
                        INSERT INTO comparison_runs(comparison_id, run_id)
                        SELECT :comparison_id, id
                        FROM runs
                        WHERE experiment_id = :experiment_id
                            OR id IN (SELECT run_id FROM experiment_reused_runs WHERE experiment_id = :experiment_id)
                        ON CONFLICT(comparison_id, run_id) DO NOTHING
                        """)
                .param("comparison_id", comparisonId)
                .param("experiment_id", experimentId)
                .update();
        touchComparison(comparisonId);
    }

    public void addRunsToComparison(String comparisonId, List<String> runIds) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String runId : runIds) {
            if (runId != null && !runId.isBlank()) {
                unique.add(runId);
            }
        }
        for (String runId : unique) {
            jdbc.sql("""
                            INSERT INTO comparison_runs(comparison_id, run_id)
                            VALUES (:comparison_id, :run_id)
                            ON CONFLICT(comparison_id, run_id) DO NOTHING
                            """)
                    .param("comparison_id", comparisonId)
                    .param("run_id", runId)
                    .update();
        }
        touchComparison(comparisonId);
    }

    public int countComparisonRuns(String comparisonId) {
        Map<String, Object> row = jdbc.sql("SELECT COUNT(*) AS n FROM comparison_runs WHERE comparison_id = :id")
                .param("id", comparisonId)
                .query()
                .singleRow();
        return asInt(row.get("n"));
    }

    private void touchComparison(String comparisonId) {
        jdbc.sql("UPDATE comparisons SET updated_at = :updated WHERE id = :id")
                .param("id", comparisonId)
                .param("updated", Instant.now().toString())
                .update();
    }

    public void updateComparisonMeta(String id, String name, String description) {
        jdbc.sql("""
                        UPDATE comparisons
                        SET name = :name, description = :description, updated_at = :updated
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("name", SecretRedactor.redact(name))
                .param("description", SecretRedactor.redact(description))
                .param("updated", Instant.now().toString())
                .update();
    }

    public void updateExperimentDesign(String id, String name, String description, String requestJson) {
        jdbc.sql("""
                UPDATE comparisons SET name = :name, description = :description, request_json = :request, updated_at = :updated
                WHERE id = :id
                """).param("id", id).param("name", SecretRedactor.redact(name))
                .param("description", SecretRedactor.redact(description)).param("request", SecretRedactor.redact(requestJson))
                .param("updated", Instant.now().toString()).update();
    }

    public List<String> comparisonMembers(String id) {
        return jdbc.sql("SELECT run_id FROM comparison_runs WHERE comparison_id = :id ORDER BY run_id")
                .param("id", id).query(String.class).list();
    }

    public void replaceComparisonMembers(String id, List<String> members) {
        jdbc.sql("DELETE FROM comparison_runs WHERE comparison_id = :id").param("id", id).update();
        addRunsToComparison(id, members);
    }

    public List<Map<String, Object>> coverageRuns() {
        return coverageRuns(false);
    }

    public List<Map<String, Object>> coverageRuns(boolean includeArchived) {
        return jdbc.sql("""
                SELECT r.id, r.experiment_id, r.status, r.success, r.failure_category, r.failure_kind, r.build_success,
                       r.config_json, r.environment_json, r.task_id, r.task_family, r.task_version, r.language, r.agent,
                       r.model, r.model_snapshot, r.skill_id, r.skill_name, r.tooling_profile, r.archived, r.created_at,
                       e.batch_number, e.status AS batch_status, r.batch_run_number, r.run_number
                FROM runs r LEFT JOIN experiments e ON e.id = r.experiment_id
                WHERE :include_archived = 1 OR COALESCE(r.archived, 0) = 0
                ORDER BY r.created_at, r.id
                """).param("include_archived", includeArchived ? 1 : 0).query().listOfRows();
    }

    public Optional<Map<String, Object>> findComparison(String id) {
        return firstRow(jdbc.sql(comparisonSelect() + " WHERE c.id = :id")
                .param("id", id)
                .query()
                .listOfRows());
    }

    public List<Map<String, Object>> listComparisons(boolean includeArchived) {
        return jdbc.sql(comparisonSelect() + """
                 WHERE c.batch_id IS NULL AND (:include_archived = 1 OR c.archived = 0)
                 ORDER BY c.created_at DESC
                """)
                .param("include_archived", includeArchived ? 1 : 0)
                .query()
                .listOfRows();
    }

    public boolean updateComparisonPreferences(String id, Boolean favorite, Boolean archived) {
        return jdbc.sql("""
                UPDATE comparisons
                SET favorite = COALESCE(:favorite, favorite), archived = COALESCE(:archived, archived)
                WHERE id = :id
                """)
                .param("favorite", favorite == null ? null : favorite ? 1 : 0)
                .param("archived", archived == null ? null : archived ? 1 : 0)
                .param("id", id)
                .update() != 0;
    }

    private String comparisonSelect() {
        return """
                SELECT c.*,
                       e.batch_number,
                       COALESCE(e.status, 'open') AS status,
                       COALESCE(s.run_count, 0) AS run_count,
                       COALESCE(s.successes, 0) AS successes,
                       COALESCE(s.completed, 0) AS completed,
                       COALESCE(s.active_runs, 0) AS active_runs,
                       COALESCE(s.invalid_runs, 0) AS invalid_runs,
                       COALESCE(s.archived_runs, 0) AS archived_runs
                FROM comparisons c
                LEFT JOIN experiments e ON e.id = COALESCE(c.batch_id, c.id)
                LEFT JOIN (
                    SELECT cr.comparison_id,
                           SUM(CASE WHEN COALESCE(r.archived, 0) = 0 THEN 1 ELSE 0 END) AS run_count,
                           SUM(CASE WHEN COALESCE(r.archived, 0) = 0 AND r.success = 1 THEN 1 ELSE 0 END) AS successes,
                           SUM(CASE WHEN COALESCE(r.archived, 0) = 0 AND r.status IN ('succeeded','failed') THEN 1 ELSE 0 END) AS completed,
                           SUM(CASE WHEN COALESCE(r.archived, 0) = 0 AND r.status IN ('queued','preparing','agent_running','evaluating') THEN 1 ELSE 0 END) AS active_runs,
                           SUM(CASE WHEN COALESCE(r.archived, 0) = 0 AND r.status = 'invalid' THEN 1 ELSE 0 END) AS invalid_runs,
                           SUM(CASE WHEN COALESCE(r.archived, 0) = 1 THEN 1 ELSE 0 END) AS archived_runs
                    FROM comparison_runs cr
                    JOIN runs r ON r.id = cr.run_id
                    GROUP BY cr.comparison_id
                ) s ON s.comparison_id = c.id
                """;
    }

    public void insertPerfSession(Map<String, Object> fields) {
        jdbc.sql("""
                        INSERT INTO perf_sessions(id, run_id, created_at, finished_at, status, settings_json, tracks, error, stdout_path)
                        VALUES (:id, :run_id, :created_at, :finished_at, :status, :settings_json, :tracks, :error, :stdout_path)
                        """)
                .params(redactedFields(fields))
                .update();
    }

    public List<Map<String, Object>> unfinishedPerfSessions() {
        return jdbc.sql("SELECT * FROM perf_sessions WHERE status = 'running'").query().listOfRows();
    }

    public void interruptUnfinishedPerfSessions() {
        jdbc.sql("""
                UPDATE perf_sessions
                SET status = 'interrupted', error = 'Measurement ended without a recorded completion.'
                WHERE status = 'running'
                """).update();
    }

    public void updatePerfSession(String id, Map<String, Object> fields) {
        StringBuilder sql = new StringBuilder("UPDATE perf_sessions SET ");
        boolean first = true;
        Map<String, Object> params = redactedFields(fields);
        params.put("id", id);
        for (String key : fields.keySet()) {
            if (!first) {
                sql.append(", ");
            }
            sql.append(key).append(" = :").append(key);
            first = false;
        }
        sql.append(" WHERE id = :id");
        jdbc.sql(sql.toString()).params(params).update();
    }

    public void replacePerfMetrics(String sessionId, List<MetricValue> metrics) {
        jdbc.sql("DELETE FROM perf_metrics WHERE session_id = :id").param("id", sessionId).update();
        for (MetricValue metric : metrics) {
            Integer n = parseCount(metric.explanation());
            jdbc.sql("""
                            INSERT INTO perf_metrics(session_id, name, value, unit, n, source, explanation)
                            VALUES (:session_id, :name, :value, :unit, :n, :source, :explanation)
                            """)
                    .param("session_id", sessionId)
                    .param("name", metric.name())
                    .param("value", metric.value())
                    .param("unit", metric.unit())
                    .param("n", n)
                    .param("source", metric.source().id())
                    .param("explanation", metric.explanation())
                    .update();
        }
    }

    public List<Map<String, Object>> perfSessionsForRun(String runId) {
        return jdbc.sql("SELECT * FROM perf_sessions WHERE run_id = :id ORDER BY created_at DESC")
                .param("id", runId)
                .query()
                .listOfRows();
    }

    public List<Map<String, Object>> perfSessionsForRuns(List<String> runIds) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (runIds == null) {
            return rows;
        }
        for (String runId : runIds) {
            rows.addAll(perfSessionsForRun(runId));
        }
        return rows;
    }

    public List<Map<String, Object>> perfMetricsForSession(String sessionId) {
        return jdbc.sql("SELECT * FROM perf_metrics WHERE session_id = :id ORDER BY name")
                .param("id", sessionId)
                .query()
                .listOfRows();
    }

    public List<String> observedRuntimeMetricNames() {
        List<Map<String, Object>> rows = jdbc.sql("""
                        SELECT DISTINCT name FROM metrics WHERE name LIKE 'runtime.%' OR name LIKE 'track.%'
                        UNION
                        SELECT DISTINCT name FROM perf_metrics WHERE name LIKE 'runtime.%' OR name LIKE 'track.%'
                        ORDER BY 1
                        """)
                .query()
                .listOfRows();
        List<String> names = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (row.get("name") != null) {
                names.add(String.valueOf(row.get("name")));
            }
        }
        return names;
    }

    private static Integer parseCount(String explanation) {
        if (explanation == null) {
            return null;
        }
        if (explanation.startsWith("n=")) {
            try {
                return Integer.parseInt(explanation.substring(2).split("\\s")[0]);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private int maxPlusOne(String sql) {
        Map<String, Object> row = jdbc.sql(sql).query().singleRow();
        return asInt(row.get("n")) + 1;
    }

    private int asInt(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private Optional<Map<String, Object>> firstRow(List<Map<String, Object>> rows) {
        return rows.stream().findFirst();
    }
    private static Map<String, Object> redactedFields(Map<String, Object> fields) {
        Map<String, Object> safe = new LinkedHashMap<>();
        fields.forEach((key, value) -> safe.put(key, value instanceof String text ? SecretRedactor.redact(text) : value));
        return safe;
    }
}
