package io.github.ondrakodat.codevisualiser.project;

import java.util.Optional;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class DependencyStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;

    DependencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(UUID analysisId, DependencyAnalysis analysis) {
        jdbc.sql("""
                INSERT INTO dependency_analyses (analysis_id, details)
                VALUES (:id, CAST(:details AS jsonb))
                """).param("id", analysisId).param("details", JSON.writeValueAsString(analysis)).update();
    }

    Optional<DependencyAnalysis> find(UUID analysisId) {
        return jdbc.sql("SELECT details FROM dependency_analyses WHERE analysis_id = :id").param("id", analysisId)
                .query((row, index) -> JSON.readValue(row.getString("details"), DependencyAnalysis.class)).optional();
    }
}
