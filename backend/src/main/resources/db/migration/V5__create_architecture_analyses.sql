CREATE TABLE architecture_analyses (
    analysis_id UUID PRIMARY KEY REFERENCES analysis_runs (id) ON DELETE CASCADE,
    details JSONB NOT NULL CHECK (jsonb_typeof(details) = 'object')
);
