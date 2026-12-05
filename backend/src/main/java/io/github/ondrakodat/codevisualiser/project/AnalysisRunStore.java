package io.github.ondrakodat.codevisualiser.project;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata;
import io.github.ondrakodat.codevisualiser.repository.RepositorySnapshot;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Repository
class AnalysisRunStore {

    static final int CAPACITY = 20;
    private static final String ANALYZER_VERSION = "repository-import/5";
    private static final long QUEUE_ADMISSION_LOCK = 1_731_824_027L;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final RowMapper<AnalysisRun> RUN = (row, index) -> {
        String metadata = row.getString("metadata");
        return new AnalysisRun(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
                AnalysisRun.Status.valueOf(row.getString("status")), timestamp(row, "requested_at"),
                timestamp(row, "started_at"), timestamp(row, "finished_at"), row.getString("analyzer_version"),
                row.getString("commit_id"), row.getString("failure_code"),
                metadata == null ? null : JSON.readValue(metadata, RepositoryMetadata.class));
    };

    private final JdbcClient jdbc;
    private final JavaSourceStore javaSources;
    private final DependencyStore dependencies;
    private final ArchitectureStore architectures;
    private final ExecutionFlowStore executionFlows;

    AnalysisRunStore(JdbcClient jdbc, JavaSourceStore javaSources, DependencyStore dependencies,
                     ArchitectureStore architectures, ExecutionFlowStore executionFlows) {
        this.jdbc = jdbc;
        this.javaSources = javaSources;
        this.dependencies = dependencies;
        this.architectures = architectures;
        this.executionFlows = executionFlows;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    AnalysisRun queue(UUID projectId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:lock)").param("lock", QUEUE_ADMISSION_LOCK)
                .query((row, index) -> Boolean.TRUE).single();
        long active = jdbc.sql("SELECT count(*) FROM analysis_runs WHERE status IN ('QUEUED', 'RUNNING')")
                .query(Long.class).single();
        if (active >= CAPACITY) {
            throw new QueueFullException();
        }
        return jdbc.sql("""
                INSERT INTO analysis_runs (id, project_id, status, analyzer_version)
                VALUES (:id, :projectId, 'QUEUED', :version)
                ON CONFLICT (project_id) WHERE status IN ('QUEUED', 'RUNNING') DO NOTHING
                RETURNING *
                """).param("id", UUID.randomUUID()).param("projectId", projectId).param("version", ANALYZER_VERSION)
                .query(RUN).optional().orElseThrow(ActiveRunException::new);
    }

    Optional<ClaimedImport> claimNext() {
        return jdbc.sql("""
                WITH next_run AS (
                    SELECT id FROM analysis_runs WHERE status = 'QUEUED'
                    ORDER BY requested_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                ), claimed AS (
                    UPDATE analysis_runs AS run
                    SET status = 'RUNNING', started_at = GREATEST(clock_timestamp(), run.requested_at),
                        analyzer_version = :version
                    FROM next_run WHERE run.id = next_run.id
                    RETURNING run.id, run.project_id
                )
                SELECT claimed.id, projects.repository_url
                FROM claimed JOIN projects ON projects.id = claimed.project_id
                """).param("version", ANALYZER_VERSION).query((row, index) -> new ClaimedImport(row.getObject("id", UUID.class),
                row.getString("repository_url"))).optional();
    }

    @Transactional
    void succeed(UUID id, RepositorySnapshot snapshot) {
        RepositoryMetadata metadata = snapshot.metadata();
        int published = jdbc.sql("""
                UPDATE analysis_runs
                SET status = 'SUCCEEDED', finished_at = GREATEST(clock_timestamp(), started_at),
                    commit_id = :commitId, metadata = CAST(:metadata AS jsonb)
                WHERE id = :id AND status = 'RUNNING'
                """).param("id", id).param("commitId", metadata.commitId())
                .param("metadata", JSON.writeValueAsString(metadata)).update();
        if (published != 0) {
            javaSources.insert(id, snapshot.javaSource());
            dependencies.insert(id, snapshot.dependencies());
            architectures.insert(id, snapshot.architecture());
            executionFlows.insert(id, snapshot.executionFlow());
        }
    }

    void fail(UUID id, String code) {
        jdbc.sql("""
                UPDATE analysis_runs
                SET status = 'FAILED', finished_at = GREATEST(clock_timestamp(), started_at), failure_code = :code
                WHERE id = :id AND status = 'RUNNING'
                """).param("id", id).param("code", code).update();
    }

    void expireAbandoned() {
        jdbc.sql("""
                UPDATE analysis_runs
                SET status = 'FAILED', finished_at = clock_timestamp(), failure_code = 'worker_interrupted'
                WHERE status = 'RUNNING' AND started_at < clock_timestamp() - INTERVAL '2 minutes'
                """).update();
    }

    Optional<AnalysisRun> find(UUID projectId, UUID analysisId) {
        return jdbc.sql("SELECT * FROM analysis_runs WHERE project_id = :projectId AND id = :analysisId")
                .param("projectId", projectId).param("analysisId", analysisId).query(RUN).optional();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    AnalysisPage list(UUID projectId, int page, int size) {
        List<AnalysisRun> items = jdbc.sql("""
                SELECT id, project_id, status, requested_at, started_at, finished_at,
                    analyzer_version, commit_id, failure_code, NULL AS metadata
                FROM analysis_runs WHERE project_id = :projectId
                ORDER BY requested_at DESC, id DESC LIMIT :size OFFSET :offset
                """).param("projectId", projectId).param("size", size).param("offset", (long) page * size)
                .query(RUN).list();
        long total = jdbc.sql("SELECT count(*) FROM analysis_runs WHERE project_id = :projectId")
                .param("projectId", projectId).query(Long.class).single();
        return new AnalysisPage(items, page, size, total, Math.ceilDiv(total, size));
    }

    private static Instant timestamp(ResultSet row, String column) throws SQLException {
        OffsetDateTime timestamp = row.getObject(column, OffsetDateTime.class);
        return timestamp == null ? null : timestamp.toInstant();
    }

    record ClaimedImport(UUID id, String repositoryUrl) {
    }

    record AnalysisPage(List<AnalysisRun> items, int page, int size, long totalElements, long totalPages) {
    }

    static final class ActiveRunException extends RuntimeException {
    }

    static final class QueueFullException extends RuntimeException {
    }
}
