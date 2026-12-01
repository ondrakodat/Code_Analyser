package io.github.ondrakodat.codevisualiser.project;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Repository
class JavaSourceStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;
    private final JdbcTemplate batches;

    JavaSourceStore(JdbcClient jdbc, JdbcTemplate batches) {
        this.jdbc = jdbc;
        this.batches = batches;
    }

    void insert(UUID analysisId, JavaSourceAnalysis analysis) {
        JavaSourceAnalysis.Summary summary = analysis.summary();
        jdbc.sql("""
                INSERT INTO java_source_analyses (analysis_id, discovered_files, parsed_files, invalid_files, skipped_files)
                VALUES (:id, :discovered, :parsed, :invalid, :skipped)
                """).param("id", analysisId).param("discovered", summary.discoveredFiles())
                .param("parsed", summary.parsedFiles()).param("invalid", summary.invalidFiles())
                .param("skipped", summary.skippedFiles()).update();
        batches.batchUpdate("""
                INSERT INTO java_source_files (analysis_id, path, details)
                VALUES (?, ?, CAST(? AS jsonb))
                """, analysis.files(), 50, (statement, file) -> {
            statement.setObject(1, analysisId);
            statement.setString(2, file.path());
            statement.setString(3, JSON.writeValueAsString(file));
        });
    }

    @Transactional(readOnly = true)
    Optional<SourcePage> find(UUID analysisId, int page, int size) {
        Optional<JavaSourceAnalysis.Summary> summary = jdbc.sql("""
                SELECT discovered_files, parsed_files, invalid_files, skipped_files
                FROM java_source_analyses WHERE analysis_id = :id
                """).param("id", analysisId).query((row, index) -> {
            int invalid = row.getInt("invalid_files");
            int skipped = row.getInt("skipped_files");
            return new JavaSourceAnalysis.Summary(row.getInt("discovered_files"), row.getInt("parsed_files"),
                    invalid, skipped, invalid + skipped == 0);
        }).optional();
        return summary.map(coverage -> {
            List<JavaSourceFile> files = jdbc.sql("""
                    SELECT details FROM java_source_files
                    WHERE analysis_id = :id ORDER BY path LIMIT :size OFFSET :offset
                    """).param("id", analysisId).param("size", size).param("offset", (long) page * size)
                    .query((row, index) -> JSON.readValue(row.getString("details"), JavaSourceFile.class)).list();
            int total = coverage.parsedFiles();
            return new SourcePage(coverage, files, page, size, total, Math.ceilDiv(total, size));
        });
    }

    record SourcePage(JavaSourceAnalysis.Summary summary, List<JavaSourceFile> items, int page, int size,
                      int totalElements, int totalPages) {
    }
}
