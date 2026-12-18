-- Part 3 (issue #95), step S8. Deploy this before SendWorkflowNotification
-- stores a task token or SubmitReassignmentDecision reads one.
-- The request service runs with ddl-auto=none and will not create the table.

CREATE TABLE IF NOT EXISTS workflow_task_token (
    workflow_task_token_id SERIAL PRIMARY KEY,
    request_id VARCHAR(255) NOT NULL,
    purpose VARCHAR(64) NOT NULL,
    task_token TEXT NOT NULL,
    consumed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_workflow_task_token_open
    ON workflow_task_token (request_id, purpose, created_at)
    WHERE consumed = FALSE;
