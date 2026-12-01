package io.github.ondrakodat.codevisualiser.source;

import java.util.List;

public record JavaSourceAnalysis(Summary summary, List<JavaSourceFile> files) {

    public JavaSourceAnalysis {
        files = List.copyOf(files);
    }

    public record Summary(int discoveredFiles, int parsedFiles, int invalidFiles, int skippedFiles, boolean complete) {
    }
}
