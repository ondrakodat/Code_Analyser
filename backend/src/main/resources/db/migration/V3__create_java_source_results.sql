CREATE TABLE java_source_analyses (
    analysis_id UUID PRIMARY KEY REFERENCES analysis_runs (id) ON DELETE CASCADE,
    discovered_files INTEGER NOT NULL CHECK (discovered_files >= 0),
    parsed_files INTEGER NOT NULL CHECK (parsed_files >= 0),
    invalid_files INTEGER NOT NULL CHECK (invalid_files >= 0),
    skipped_files INTEGER NOT NULL CHECK (skipped_files >= 0),
    CONSTRAINT ck_java_source_coverage CHECK (discovered_files = parsed_files + invalid_files + skipped_files)
);

CREATE TABLE java_source_files (
    analysis_id UUID NOT NULL REFERENCES java_source_analyses (analysis_id) ON DELETE CASCADE,
    path VARCHAR(1024) COLLATE "C" NOT NULL,
    details JSONB NOT NULL,
    PRIMARY KEY (analysis_id, path)
);
