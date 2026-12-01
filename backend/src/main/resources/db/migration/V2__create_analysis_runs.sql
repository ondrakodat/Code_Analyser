CREATE TABLE analysis_runs (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES projects (id),
    status VARCHAR(16) NOT NULL,
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    started_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE,
    analyzer_version VARCHAR(40) NOT NULL,
    commit_id VARCHAR(40) CHECK (commit_id IS NULL OR commit_id ~ '^[0-9a-f]{40}$'),
    failure_code VARCHAR(40),
    metadata JSONB,
    CONSTRAINT ck_analysis_run_state CHECK (
        (status = 'QUEUED' AND started_at IS NULL AND finished_at IS NULL
            AND commit_id IS NULL AND failure_code IS NULL AND metadata IS NULL)
        OR (status = 'RUNNING' AND started_at IS NOT NULL AND finished_at IS NULL
            AND commit_id IS NULL AND failure_code IS NULL AND metadata IS NULL)
        OR (status = 'SUCCEEDED' AND started_at IS NOT NULL AND finished_at IS NOT NULL
            AND commit_id IS NOT NULL AND failure_code IS NULL AND metadata IS NOT NULL)
        OR (status = 'FAILED' AND finished_at IS NOT NULL
            AND commit_id IS NULL AND failure_code IS NOT NULL AND metadata IS NULL)
    )
);

CREATE INDEX ix_analysis_runs_history ON analysis_runs (project_id, requested_at DESC, id DESC);
CREATE INDEX ix_analysis_runs_queued ON analysis_runs (requested_at, id) WHERE status = 'QUEUED';
CREATE UNIQUE INDEX ux_analysis_runs_active_project ON analysis_runs (project_id)
    WHERE status IN ('QUEUED', 'RUNNING');
