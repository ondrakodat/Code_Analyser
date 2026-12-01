CREATE TABLE projects (
    id UUID PRIMARY KEY,
    repository_url VARCHAR(2048) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_projects_repository_url UNIQUE (repository_url)
);

CREATE INDEX ix_projects_created_at_id ON projects (created_at DESC, id DESC);
