package io.github.ondrakodat.codevisualiser.source;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class JavaSnapshotAnalyzerTest {

    @Test
    void reportsPartialCoverageAndAvoidsReadingSkippedBlobs() throws IOException {
        var snapshot = new JavaSnapshotAnalyzer();
        visit(snapshot, "Valid.java", "package fixture; class Valid {}");
        visit(snapshot, "Invalid.java", "class Invalid {");
        snapshot.visit("Oversize.java", JavaSourceAnalyzer.MAX_FILE_BYTES + 1, () -> fail("Oversize blob was read"));
        snapshot.visit(null, 20, () -> fail("A path unsuitable for export was read"));

        JavaSourceAnalysis analysis = snapshot.finish();
        assertEquals(new JavaSourceAnalysis.Summary(4, 1, 1, 2, false), analysis.summary());
        assertEquals(List.of("Valid.java"), analysis.files().stream().map(JavaSourceFile::path).toList());
        assertEquals("fixture", analysis.files().getFirst().packageName());
    }

    @Test
    void countsAdditionalFilesWithoutExceedingTheParseBudget() throws IOException {
        var snapshot = new JavaSnapshotAnalyzer();
        for (int i = 0; i < JavaSnapshotAnalyzer.MAX_ATTEMPTED_FILES; i++) {
            visit(snapshot, "Fixture" + i + ".java", "class Fixture {}");
        }
        snapshot.visit("Extra.java", 10, () -> fail("A blob beyond the file budget was read"));

        JavaSourceAnalysis analysis = snapshot.finish();
        assertEquals(JavaSnapshotAnalyzer.MAX_ATTEMPTED_FILES + 1, analysis.summary().discoveredFiles());
        assertEquals(JavaSnapshotAnalyzer.MAX_ATTEMPTED_FILES, analysis.summary().parsedFiles());
        assertEquals(1, analysis.summary().skippedFiles());
        assertFalse(analysis.summary().complete());
        assertTrue(new JavaSnapshotAnalyzer().finish().summary().complete());
    }

    private static void visit(JavaSnapshotAnalyzer snapshot, String path, String content) throws IOException {
        byte[] source = content.getBytes(StandardCharsets.UTF_8);
        snapshot.visit(path, source.length, () -> source);
    }
}
