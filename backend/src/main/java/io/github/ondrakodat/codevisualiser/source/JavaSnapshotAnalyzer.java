package io.github.ondrakodat.codevisualiser.source;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.json.JsonMapper;

public final class JavaSnapshotAnalyzer {

    static final int MAX_ATTEMPTED_FILES = 300;
    private static final long MAX_TOTAL_SOURCE_BYTES = 8L * 1024 * 1024;
    private static final int MAX_FILE_RESULT_BYTES = 256 * 1024;
    private static final int MAX_TOTAL_RESULT_BYTES = 4 * 1024 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JavaSourceAnalyzer analyzer = new JavaSourceAnalyzer();
    private final List<JavaSourceFile> files = new ArrayList<>();
    private int discovered;
    private int attempted;
    private int invalid;
    private int skipped;
    private long sourceBytes;
    private int resultBytes;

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
            case PARSED -> collect(result.file());
        }
    }

    private void collect(JavaSourceFile file) {
        int size = JSON.writeValueAsBytes(file).length;
        if (size > MAX_FILE_RESULT_BYTES || resultBytes + size > MAX_TOTAL_RESULT_BYTES) {
            skipped++;
            return;
        }
        resultBytes += size;
        files.add(file);
    }

    public JavaSourceAnalysis finish() {
        var summary = new JavaSourceAnalysis.Summary(discovered, files.size(), invalid, skipped, invalid + skipped == 0);
        return new JavaSourceAnalysis(summary, files);
    }

    @FunctionalInterface
    public interface SourceReader {
        byte[] read() throws IOException;
    }
}
