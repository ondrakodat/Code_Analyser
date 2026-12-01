package io.github.ondrakodat.codevisualiser.source;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalyzer;
import io.github.ondrakodat.codevisualiser.architecture.HttpEndpoint;
import tools.jackson.databind.json.JsonMapper;

public final class JavaSnapshotAnalyzer {

    static final int MAX_ATTEMPTED_FILES = 300;
    private static final long MAX_TOTAL_SOURCE_BYTES = 8L * 1024 * 1024;
    private static final int MAX_FILE_RESULT_BYTES = 256 * 1024;
    private static final int MAX_TOTAL_RESULT_BYTES = 4 * 1024 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JavaSourceAnalyzer analyzer = new JavaSourceAnalyzer();
    private final List<JavaSourceFile> files = new ArrayList<>();
    private final List<HttpEndpoint> endpoints = new ArrayList<>();
    private int discovered;
    private int attempted;
    private int invalid;
    private int skipped;
    private long sourceBytes;
    private int resultBytes;
    private boolean endpointsTruncated;

    public void visit(String displayPath, long size, SourceReader reader) throws IOException {
        discovered++;
        if (displayPath == null || size > JavaSourceAnalyzer.MAX_FILE_BYTES
                || attempted >= MAX_ATTEMPTED_FILES || sourceBytes + size > MAX_TOTAL_SOURCE_BYTES) {
            skipped++;
            return;
        }

        attempted++;
        sourceBytes += size;
        JavaSourceAnalyzer.Result result = analyzer.analyze(displayPath, reader.read());
        switch (result.status()) {
            case INVALID_SOURCE -> invalid++;
            case LIMIT_EXCEEDED -> skipped++;
            case PARSED -> collect(result);
        }
    }

    private void collect(JavaSourceAnalyzer.Result result) {
        JavaSourceFile file = result.file();
        int size = JSON.writeValueAsBytes(file).length;
        if (size > MAX_FILE_RESULT_BYTES || resultBytes + size > MAX_TOTAL_RESULT_BYTES) {
            skipped++;
            return;
        }
        resultBytes += size;
        files.add(file);
        var mappings = result.springMappings();
        int remaining = ArchitectureAnalyzer.MAX_ENDPOINTS - endpoints.size();
        endpointsTruncated |= mappings.truncated() || mappings.endpoints().size() > remaining;
        endpoints.addAll(mappings.endpoints().stream().limit(remaining).toList());
    }

    public Result finish() {
        var summary = new JavaSourceAnalysis.Summary(discovered, files.size(), invalid, skipped, invalid + skipped == 0);
        var source = new JavaSourceAnalysis(summary, files);
        return new Result(source, ArchitectureAnalyzer.analyze(source, endpoints, endpointsTruncated));
    }

    public record Result(JavaSourceAnalysis source, ArchitectureAnalysis architecture) {
    }

    @FunctionalInterface
    public interface SourceReader {
        byte[] read() throws IOException;
    }
}
