ALTER TABLE experiments ADD COLUMN launch_origin TEXT NOT NULL DEFAULT 'user_launched'
    CHECK (launch_origin IN ('user_launched', 'comparison_completion'));

UPDATE experiments
SET launch_origin = 'comparison_completion'
WHERE EXISTS (
    SELECT 1
    FROM comparisons c
    JOIN json_each(CASE WHEN json_valid(c.request_json) THEN c.request_json END, '$.builder.receipts') receipt
    WHERE CASE WHEN receipt.type = 'object' THEN json_extract(receipt.value, '$.batchId') END = experiments.id
) OR EXISTS (
    SELECT 1
    FROM comparisons c
    JOIN json_each(CASE WHEN json_valid(c.request_json) THEN c.request_json END, '$.design.followUpBatchIds') follow_up
    WHERE follow_up.value = experiments.id
);
