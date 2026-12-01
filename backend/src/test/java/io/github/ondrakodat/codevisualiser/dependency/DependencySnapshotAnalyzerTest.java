package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class DependencySnapshotAnalyzerTest {

    @Test
    void reportsCoverageAndDoesNotReadOversizeOrUnsafeManifestPaths() throws IOException {
        var analyzer = new DependencySnapshotAnalyzer();
        visit(analyzer, "pom.xml", """
                <project><groupId>fixture</groupId><artifactId>sample</artifactId><version>1</version></project>
                """);
        visit(analyzer, "nested/pom.xml", "<project>");
        analyzer.visit("nested/build.gradle", DependencySnapshotAnalyzer.MAX_MANIFEST_BYTES + 1,
                () -> fail("Oversize manifest was read"));
        analyzer.visit(null, 10, () -> fail("Unsafe manifest path was read"));

        assertEquals(new DependencyAnalysis.Coverage(4, 1, 1, 2, true), analyzer.finish().coverage());
        assertEquals("sample", analyzer.finish().modules().getFirst().name());
        assertTrue(DependencySnapshotAnalyzer.supports("nested/gradle/libs.versions.toml"));
        assertFalse(DependencySnapshotAnalyzer.supports("custom/libs.versions.toml"));
        assertFalse(DependencySnapshotAnalyzer.supports("gradle.properties"));
    }

    @Test
    void capsManifestReadsAcrossTheSnapshot() throws IOException {
        var analyzer = new DependencySnapshotAnalyzer();
        for (int i = 0; i < DependencySnapshotAnalyzer.MAX_MANIFESTS; i++) {
            visit(analyzer, "module-" + i + "/build.gradle", "version = '1'");
        }
        analyzer.visit("extra/build.gradle", 10, () -> fail("Manifest beyond the snapshot limit was read"));
        var result = analyzer.finish();
        assertEquals(DependencySnapshotAnalyzer.MAX_MANIFESTS, result.coverage().parsedManifests());
        assertEquals(1, result.coverage().skippedManifests());
        assertTrue(result.coverage().truncated());
    }

    private static void visit(DependencySnapshotAnalyzer analyzer, String path, String content) throws IOException {
        byte[] source = content.getBytes(StandardCharsets.UTF_8);
        analyzer.visit(path, source.length, () -> source);
    }
}
