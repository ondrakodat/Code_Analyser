package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import io.github.ondrakodat.codevisualiser.dependency.BuildModule.Request;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.BuildTool;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Coverage;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.LinkKind;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Module;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.ModuleLink;
import org.junit.jupiter.api.Test;

import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.TargetKind.EXTERNAL;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.TargetKind.INTERNAL;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.TargetKind.UNRESOLVED;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.MODULE;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DependencyGraphTest {

    @Test
    void mapsMavenReactorCoordinatesAndFindsCyclesWithoutUsingMembershipLinks() throws IOException {
        var root = MavenManifest.parse("pom.xml", bytes("""
                <project>
                  <groupId>fixture</groupId><artifactId>parent</artifactId><version>1</version>
                  <modules><module>a</module><module>b</module></modules>
                </project>
                """));
        var a = child("a", "b", "1");
        var b = child("b", "a", "1");
        var alternate = child("external-version", "a", "2");
        var graph = DependencyGraph.build(new MavenModel(Map.of(root.path(), root, a.path(), a, b.path(), b,
                alternate.path(), alternate)).modules(), new Coverage(4, 4, 0, 0, false));

        assertEquals(List.of(List.of("maven:a/pom.xml", "maven:b/pom.xml")), graph.cycles());
        assertTrue(graph.moduleLinks().contains(new ModuleLink("maven:pom.xml", "maven:a/pom.xml", LinkKind.AGGREGATES)));
        assertTrue(graph.moduleLinks().contains(new ModuleLink("maven:a/pom.xml", "maven:pom.xml", LinkKind.INHERITS)));
        var dependency = graph.dependencies().stream()
                .filter(edge -> edge.fromModuleId().equals("maven:external-version/pom.xml")).findFirst().orElseThrow();
        assertEquals(EXTERNAL, dependency.targetKind());
        assertNull(dependency.toModuleId());
        assertEquals("2", dependency.version());
        assertFalse(graph.coverage().truncated());
    }

    @Test
    void scopesGradleEdgesToTheirOwnBuildAndHighlightsSelectedSelfCycles() throws IOException {
        var settings = GradleScript.parseSettings("settings.gradle.kts", bytes("""
                rootProject.name = "demo"
                include(":app", ":core", ":nested:child")
                project(":app").projectDir = file("modules/app")
                """));
        var app = GradleScript.parseBuild("modules/app/build.gradle.kts", bytes("""
                dependencies {
                    implementation(project(":core"))
                    api(project(":missing"))
                    implementation(libs.json)
                }
                """));
        var core = GradleScript.parseBuild("core/build.gradle", bytes("""
                version = "2.0"
                dependencies { implementation(project(":core")) }
                """));
        var standalone = GradleScript.parseBuild("standalone/build.gradle", bytes("""
                dependencies { implementation(project(":core")) }
                """));
        var catalog = GradleCatalog.parse(bytes("[libraries]\njson = \"org.example:json:1.0\""));
        var graph = DependencyGraph.build(new GradleModel(List.of(app, core, standalone), List.of(settings),
                Map.of("gradle/libs.versions.toml", catalog)).modules(), new Coverage(5, 5, 0, 0, false));

        var appEdge = graph.dependencies().stream().filter(edge -> edge.fromModuleId().equals("gradle:.:app")
                && ":core".equals(edge.reference())).findFirst().orElseThrow();
        assertEquals(INTERNAL, appEdge.targetKind());
        assertEquals("gradle:.:core", appEdge.toModuleId());
        assertEquals("2.0", appEdge.version());
        assertEquals(MODULE, appEdge.versionSource());
        assertEquals(List.of(List.of("gradle:.:core")), graph.cycles());
        assertTrue(graph.moduleLinks().contains(new ModuleLink("gradle:.:nested", "gradle:.:nested:child", LinkKind.INCLUDES)));
        assertTrue(graph.dependencies().stream().anyMatch(edge -> edge.fromModuleId().equals("gradle:standalone:")
                && edge.targetKind() == UNRESOLVED));
        assertTrue(graph.dependencies().stream().anyMatch(edge -> "json".equals(edge.name())
                && edge.targetKind() == EXTERNAL && "1.0".equals(edge.version())));
    }

    @Test
    void boundsDependencyOutputAndMarksCoverageAsTruncated() {
        List<Request> requests = IntStream.rangeClosed(0, DependencyGraph.MAX_DEPENDENCIES)
                .mapToObj(index -> new Request("fixture", "external-" + index, null, UNKNOWN, "compile",
                        null, null, false, "jar", null)).toList();
        var model = new BuildModule(new Module("maven:pom.xml", BuildTool.MAVEN, "", "pom.xml", "fixture", "demo", "1"),
                requests, List.of(), null, null, null);
        var graph = DependencyGraph.build(List.of(model), new Coverage(1, 1, 0, 0, false));
        assertEquals(DependencyGraph.MAX_DEPENDENCIES, graph.dependencies().size());
        assertTrue(graph.coverage().truncated());
        assertTrue(graph.cycles().isEmpty());
    }

    private static MavenManifest child(String artifact, String target, String version) throws IOException {
        return MavenManifest.parse(artifact + "/pom.xml", bytes("""
                <project>
                  <parent><groupId>fixture</groupId><artifactId>parent</artifactId><version>1</version></parent>
                  <artifactId>%s</artifactId>
                  <dependencies><dependency><groupId>fixture</groupId><artifactId>%s</artifactId><version>%s</version>
                  </dependency></dependencies>
                </project>
                """.formatted(artifact, target, version)));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
