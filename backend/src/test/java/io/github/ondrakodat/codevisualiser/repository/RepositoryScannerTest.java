package io.github.ondrakodat.codevisualiser.repository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata.Language;
import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata.ProjectFileKind;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.TreeFormatter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoryScannerTest {

    @Test
    void identifiesLocalProjectFilesWithoutFollowingLinksOrGitlinks() throws IOException {
        try (ImportWorkspace workspace = new ImportWorkspace();
             BoundedGitRepository repository = new BoundedGitRepository(workspace.directory());
             ObjectInserter objects = repository.newObjectInserter()) {
            repository.create(true);
            byte[] data = "data".getBytes(StandardCharsets.UTF_8);
            ObjectId blob = objects.insert(Constants.OBJ_BLOB, data);
            byte[] javaSource = """
                    package fixture;
                    @org.springframework.web.bind.annotation.RestController
                    class Main {
                        @org.springframework.web.bind.annotation.GetMapping("/sample")
                        void run() { task(); }
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            ObjectId sourceBlob = objects.insert(Constants.OBJ_BLOB, javaSource);
            byte[] pom = """
                    <project><groupId>fixture</groupId><artifactId>app</artifactId><version>1.0</version>
                      <dependencies><dependency><groupId>fixture</groupId><artifactId>library</artifactId>
                        <version>2.0</version></dependency></dependencies></project>
                    """.getBytes(StandardCharsets.UTF_8);
            ObjectId pomBlob = objects.insert(Constants.OBJ_BLOB, pom);
            TreeFormatter module = new TreeFormatter();
            module.append("Main.java", FileMode.REGULAR_FILE, sourceBlob);
            module.append("dev.sh", FileMode.EXECUTABLE_FILE, blob);
            module.append("pom.xml", FileMode.REGULAR_FILE, pomBlob);

            TreeFormatter root = new TreeFormatter();
            root.append("Dockerfile.dev", FileMode.REGULAR_FILE, blob);
            root.append("app", FileMode.TREE, objects.insert(module));
            root.append("build.gradle.kts", FileMode.REGULAR_FILE, blob);
            root.append("compose.override.yml", FileMode.REGULAR_FILE, blob);
            root.append("ignored.java", FileMode.SYMLINK, blob);
            root.append("linked", FileMode.GITLINK, ObjectId.fromString("1234567890123456789012345678901234567890"));
            root.append("package.json", FileMode.REGULAR_FILE, blob);
            root.append("settings.gradle", FileMode.REGULAR_FILE, blob);
            ObjectId commit = insertCommit(objects, root);

            RepositorySnapshot snapshot = RepositoryScanner.scan(repository, commit, "main", new ImportBudget());
            RepositoryMetadata metadata = snapshot.metadata();
            assertEquals(commit.name(), metadata.commitId());
            assertEquals("main", metadata.defaultBranch());
            assertEquals(8, metadata.fileCount());
            assertEquals(6L * data.length + javaSource.length + pom.length, metadata.totalFileBytes());
            assertEquals(Map.of(Language.JAVA, 1, Language.SHELL, 1), metadata.languages());
            assertEquals(Map.of(ProjectFileKind.MAVEN, 1, ProjectFileKind.GRADLE_BUILD, 1,
                    ProjectFileKind.GRADLE_SETTINGS, 1, ProjectFileKind.NPM, 1, ProjectFileKind.DOCKERFILE, 1,
                    ProjectFileKind.DOCKER_COMPOSE, 1), metadata.projectFileCounts());
            assertTrue(metadata.projectFiles().contains(new RepositoryMetadata.ProjectFile(
                    ProjectFileKind.MAVEN, "app/pom.xml")));
            assertFalse(metadata.projectFilesTruncated());
            assertEquals(1, snapshot.javaSource().summary().parsedFiles());
            var file = snapshot.javaSource().files().getFirst();
            assertEquals("app/Main.java", file.path());
            assertEquals("fixture", file.packageName());
            assertEquals("task", file.calls().getFirst().name());
            assertEquals(3, snapshot.dependencies().coverage().parsedManifests());
            assertEquals("maven:app/pom.xml", snapshot.dependencies().dependencies().getFirst().fromModuleId());
            assertEquals("2.0", snapshot.dependencies().dependencies().getFirst().version());
            assertEquals("CONTROLLER", snapshot.architecture().components().getFirst().layer().name());
            assertEquals("/sample", snapshot.architecture().endpoints().getFirst().path());
            assertEquals("run", snapshot.architecture().endpoints().getFirst().handlerName());
        }
    }

    @Test
    void boundsTheNumberOfManifestPathsWhileKeepingTotals() throws IOException {
        try (ImportWorkspace workspace = new ImportWorkspace();
             BoundedGitRepository repository = new BoundedGitRepository(workspace.directory());
             ObjectInserter objects = repository.newObjectInserter()) {
            repository.create(true);
            ObjectId blob = objects.insert(Constants.OBJ_BLOB, new byte[0]);
            TreeFormatter module = new TreeFormatter();
            module.append("pom.xml", FileMode.REGULAR_FILE, blob);
            ObjectId tree = objects.insert(module);
            TreeFormatter root = new TreeFormatter();
            int modules = RepositoryScanner.MAX_PROJECT_FILES + 1;
            for (int i = 0; i < modules; i++) {
                root.append(String.format(Locale.ROOT, "m%03d", i), FileMode.TREE, tree);
            }

            ObjectId commit = insertCommit(objects, root);
            RepositoryMetadata result = RepositoryScanner.scan(repository, commit, null, new ImportBudget()).metadata();
            assertEquals(modules, result.projectFileCounts().get(ProjectFileKind.MAVEN));
            assertEquals(RepositoryScanner.MAX_PROJECT_FILES, result.projectFiles().size());
            assertTrue(result.projectFilesTruncated());
        }
    }

    @Test
    void rejectsASnapshotThatExceedsItsFileBudget() throws IOException {
        try (ImportWorkspace workspace = new ImportWorkspace();
             BoundedGitRepository repository = new BoundedGitRepository(workspace.directory());
             ObjectInserter objects = repository.newObjectInserter()) {
            repository.create(true);
            ObjectId blob = objects.insert(Constants.OBJ_BLOB, new byte[0]);
            TreeFormatter root = new TreeFormatter();
            for (int i = 0; i <= RepositoryScanner.MAX_FILES; i++) {
                root.append(String.format(Locale.ROOT, "f%05d.java", i), FileMode.REGULAR_FILE, blob);
            }
            ObjectId commit = insertCommit(objects, root);

            RepositoryImportException failure = assertThrows(RepositoryImportException.class,
                    () -> RepositoryScanner.scan(repository, commit, null, new ImportBudget()));
            assertEquals(RepositoryImportException.Code.IMPORT_LIMIT_EXCEEDED, failure.code());
        }
    }

    private static ObjectId insertCommit(ObjectInserter objects, TreeFormatter tree) throws IOException {
        CommitBuilder commit = new CommitBuilder();
        PersonIdent author = new PersonIdent("Fixture", "fixture@example.com");
        commit.setAuthor(author);
        commit.setCommitter(author);
        commit.setMessage("Test fixture");
        commit.setTreeId(objects.insert(tree));
        ObjectId id = objects.insert(commit);
        objects.flush();
        return id;
    }
}
