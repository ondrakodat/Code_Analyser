package io.github.ondrakodat.codevisualiser.project;

import java.util.Optional;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class ExecutionFlowStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;

    ExecutionFlowStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(UUID analysisId, ExecutionFlow execution) {
        jdbc.sql("""
                INSERT INTO execution_flows (analysis_id, details)
                VALUES (:id, CAST(:details AS jsonb))
                """).param("id", analysisId).param("details", JSON.writeValueAsString(execution)).update();
    }

    Optional<ExecutionFlow> find(UUID analysisId) {
        return jdbc.sql("SELECT details FROM execution_flows WHERE analysis_id = :id").param("id", analysisId)
                .query((row, index) -> JSON.readValue(row.getString("details"), ExecutionFlow.class)).optional();
    }
}
