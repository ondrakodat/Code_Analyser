package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.CATALOG;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.DECLARED;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.PROPERTY;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GradleScriptTest {

    @Test
    void extractsGradleScopesVersionsProjectReferencesAndPlatforms() throws IOException {
        var build = GradleScript.parseBuild("app/build.gradle.kts", bytes("""
                group = "org.fixture"
                version = "1.5"
                val junitVersion = "5.11.0"
                val secretToken = "fixture-secret"
                // dependencies { implementation("org.fake:line:1") }
                /* dependencies { implementation("org.fake:block:1") } */
                allprojects { dependencies { implementation("org.fake:shared:1") } }
                dependencies {
                    implementation("org.example:library:1.2")
                    api project(path: ':lib')
                    runtimeOnly(group = "org.example", name = "driver", version = "2.0")
                    testImplementation(
                        "org.junit:junit:${junitVersion}"
                    )
                    implementation platform("org.example:platform:3.0")
                    testRuntimeOnly(libs.junit.engine)
                    compileOnly("org.example:unknown:$secretToken")
                    annotationProcessor(providers.gradleProperty("outside"))
                    constraints { implementation("org.fake:constraint:1") }
                }
                """));
        assertEquals("org.fixture", build.group());
        assertEquals("1.5", build.version());
        var dependencies = build.dependencies();
        assertEquals(8, dependencies.size());
        assertEquals(DECLARED, dependencies.getFirst().versionSource());
        assertEquals(":lib", dependencies.get(1).projectPath());
        assertEquals("driver", dependencies.get(2).name());
        assertEquals("5.11.0", dependencies.get(3).version());
        assertEquals(PROPERTY, dependencies.get(3).versionSource());
        assertTrue(dependencies.get(4).platform());
        assertEquals("junit.engine", dependencies.get(5).catalogAlias());
        assertEquals(UNKNOWN, dependencies.get(6).versionSource());
        assertNull(dependencies.getLast().name());
        assertFalse(build.toString().contains("fixture-secret"));
    }

    @Test
    void readsLiteralIncludesAndProjectDirectories() throws IOException {
        var settings = GradleScript.parseSettings("demo/settings.gradle", bytes("""
                rootProject.name = 'demo'
                include ':lib', 'app'
                include(":nested:inner")
                include(provider("dynamic"))
                includeBuild('separate-build')
                project(':app').projectDir = file('modules/app')
                project(':lib').projectDir = file('../../outside')
                """));
        assertEquals("demo", settings.rootName());
        assertEquals(List.of(":lib", ":app", ":nested:inner"), settings.includes());
        assertEquals(Map.of(":app", "demo/modules/app"), settings.projectDirectories());
    }

    @Test
    void readsConventionalTomlCatalogVersionsAndRichConstraints() throws IOException {
        var catalog = GradleCatalog.parse(bytes("""
                [versions]
                junit = "5.11.0"
                [libraries]
                junit-engine = { module = "org.junit:junit-engine", version.ref = "junit" }
                test_support = "org.example:test-support:2.0"
                cli = { group = "org.example", name = "cli", version = { strictly = "[2.0, 3.0[", prefer = "2.1" } }
                """));
        var build = GradleScript.parseBuild("build.gradle.kts", bytes("""
                dependencies {
                    testRuntimeOnly(libs.junit.engine)
                    testImplementation libs.test.support
                    implementation(libs.cli)
                    implementation(libs.missing)
                }
                """));
        var resolved = build.dependencies().stream().map(catalog::resolve).toList();
        assertEquals("junit-engine", resolved.getFirst().name());
        assertEquals("5.11.0", resolved.getFirst().version());
        assertEquals(CATALOG, resolved.getFirst().versionSource());
        assertEquals("2.0", resolved.get(1).version());
        assertEquals("[2.0, 3.0[", resolved.get(2).version());
        assertNull(resolved.getLast().version());
        assertEquals("missing", resolved.getLast().catalogAlias());
    }

    @Test
    void rejectsMalformedInputWithoutExportingParserDiagnostics() {
        assertThrows(IOException.class, () -> GradleScript.parseBuild("build.gradle", bytes("dependencies {")));
        assertThrows(IOException.class, () -> GradleCatalog.parse(bytes("[libraries\nprivate-input")));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
