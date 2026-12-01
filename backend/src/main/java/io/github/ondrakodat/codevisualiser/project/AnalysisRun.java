package io.github.ondrakodat.codevisualiser.project;

import java.time.Instant;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata;

record AnalysisRun(UUID id, UUID projectId, Status status, Instant requestedAt, Instant startedAt,
                   Instant finishedAt, String analyzerVersion, String commitId, String failureCode,
                   RepositoryMetadata metadata) {

    enum Status {
        QUEUED, RUNNING, SUCCEEDED, FAILED
    }
}
