package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.DECLARED;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.MANAGED;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.PROPERTY;
import static io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MavenModelTest {

    @Test
    void readsLocalInheritanceAndResolvesDeclaredAndManagedVersions() throws IOException {
        var root = pom("pom.xml", """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <groupId>example</groupId><artifactId>parent</artifactId><version>1.0</version>
                  <modules><module>app</module><module>../outside</module><module>missing</module></modules>
                  <properties><lib.version>2.1</lib.version><shared.version>4.0</shared.version></properties>
                  <dependencies><dependency>
                    <groupId>third.party</groupId><artifactId>logging</artifactId><version>${shared.version}</version>
                  </dependency></dependencies>
                  <dependencyManagement><dependencies>
                    <dependency><groupId>third.party</groupId><artifactId>managed</artifactId>
                      <type>test-jar</type><classifier>tests</classifier><version>${lib.version}</version>
                      <scope>test</scope>
                    </dependency>
                    <dependency><groupId>third.party</groupId><artifactId>bom</artifactId>
                      <type>pom</type><scope>import</scope><version>1.4</version>
                    </dependency>
                  </dependencies></dependencyManagement>
                </project>
                """);
        var child = pom("app/pom.xml", """
                <project>
                  <parent><groupId>example</groupId><artifactId>parent</artifactId><version>1.0</version></parent>
                  <artifactId>app</artifactId>
                  <properties><lib.version>2.5</lib.version></properties>
                  <dependencies>
                    <dependency><groupId>third.party</groupId><artifactId>managed</artifactId>
                      <type>test-jar</type><classifier>tests</classifier>
                    </dependency>
                    <dependency><groupId>example</groupId><artifactId>core</artifactId><version>${project.version}</version></dependency>
                    <dependency><groupId>third.party</groupId><artifactId>standalone</artifactId><version>[1.0,2.0)</version></dependency>
                    <dependency><groupId>third.party</groupId><artifactId>unresolved</artifactId><version>${env.FIXTURE}</version></dependency>
                  </dependencies>
                </project>
                """);
        List<BuildModule> modules = new MavenModel(Map.of(root.path(), root, child.path(), child)).modules();
        BuildModule app = modules.getFirst();
        assertEquals("app", app.module().name());
        assertEquals("example", app.module().group());
        assertEquals("1.0", app.module().version());
        assertEquals("maven:pom.xml", app.parentId());
        assertEquals(List.of("maven:app/pom.xml"), modules.getLast().children());
        assertEquals("4.0", dependency(app, "logging").version());
        var managed = dependency(app, "managed");
        assertEquals("2.5", managed.version());
        assertEquals(MANAGED, managed.versionSource());
        assertEquals("test", managed.configuration());
        assertEquals("tests", managed.classifier());
        assertEquals(PROPERTY, dependency(app, "core").versionSource());
        assertEquals("1.0", dependency(app, "core").version());
        assertEquals(DECLARED, dependency(app, "standalone").versionSource());
        assertEquals("[1.0,2.0)", dependency(app, "standalone").version());
        assertEquals(UNKNOWN, dependency(app, "unresolved").versionSource());
        assertNull(dependency(app, "unresolved").version());
        assertTrue(dependency(app, "bom").platform());
    }

    @Test
    void ignoresUnmatchedParentsProfilesAndRecursiveProperties() throws IOException {
        var parent = pom("pom.xml", """
                <project><groupId>other</groupId><artifactId>parent</artifactId><version>1</version>
                  <dependencies><dependency><groupId>other</groupId><artifactId>ignore</artifactId></dependency></dependencies>
                </project>
                """);
        var child = pom("app/pom.xml", """
                <project><parent><groupId>expected</groupId><artifactId>parent</artifactId><version>1</version></parent>
                  <artifactId>app</artifactId>
                  <properties><one>${two}</one><two>${one}</two><secretToken>fixture-value</secretToken></properties>
                  <dependencies>
                    <dependency><groupId>other</groupId><artifactId>a</artifactId><version>${one}</version></dependency>
                    <dependency><groupId>other</groupId><artifactId>b</artifactId><version>${secretToken}</version></dependency>
                  </dependencies>
                  <profiles><profile><dependencies><dependency><groupId>other</groupId><artifactId>hidden</artifactId></dependency>
                  </dependencies></profile></profiles>
                </project>
                """);
        BuildModule app = new MavenModel(Map.of(parent.path(), parent, child.path(), child)).modules().getFirst();
        assertEquals("expected", app.module().group());
        assertNull(app.parentId());
        assertEquals(2, app.requests().size());
        assertTrue(app.requests().stream().allMatch(request -> request.version() == null));
        assertFalse(app.toString().contains("fixture-value"));
    }

    @Test
    void acceptsOnlyAWellFormedProjectDocumentWithoutADoctype() {
        assertThrows(IOException.class, () -> pom("pom.xml", "<!DOCTYPE project []><project/>"));
        assertThrows(IOException.class, () -> pom("pom.xml", "<settings/>"));
        assertThrows(IOException.class, () -> pom("pom.xml", "<project>"));
    }

    private static MavenManifest pom(String path, String content) throws IOException {
        return MavenManifest.parse(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static BuildModule.Request dependency(BuildModule module, String name) {
        return module.requests().stream().filter(request -> name.equals(request.name())).findFirst().orElseThrow();
    }
}
