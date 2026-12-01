package io.github.ondrakodat.codevisualiser.project;

import java.util.Optional;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class ArchitectureStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;

    ArchitectureStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(UUID analysisId, ArchitectureAnalysis architecture) {
        jdbc.sql("""
                INSERT INTO architecture_analyses (analysis_id, details)
                VALUES (:id, CAST(:details AS jsonb))
                """).param("id", analysisId).param("details", JSON.writeValueAsString(architecture)).update();
    }

    Optional<ArchitectureAnalysis> find(UUID analysisId) {
        return jdbc.sql("SELECT details FROM architecture_analyses WHERE analysis_id = :id").param("id", analysisId)
                .query((row, index) -> JSON.readValue(row.getString("details"), ArchitectureAnalysis.class)).optional();
    }
}
