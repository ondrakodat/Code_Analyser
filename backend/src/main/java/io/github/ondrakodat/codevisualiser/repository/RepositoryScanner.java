package io.github.ondrakodat.codevisualiser.repository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import io.github.ondrakodat.codevisualiser.dependency.DependencySnapshotAnalyzer;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlowAnalyzer;
import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata.Language;
import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata.ProjectFile;
import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata.ProjectFileKind;
import io.github.ondrakodat.codevisualiser.source.JavaSnapshotAnalyzer;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;

import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.IMPORT_LIMIT_EXCEEDED;
import static java.util.Map.entry;

final class RepositoryScanner {

    static final int MAX_FILES = 10_000;
    static final int MAX_TREE_ENTRIES = 20_000;
    static final int MAX_DEPTH = 32;
    static final long MAX_SNAPSHOT_BYTES = 64 * 1024 * 1024;
    static final int MAX_PROJECT_FILES = 100;
    private static final Pattern SAFE_DISPLAY_PATH = Pattern.compile("[A-Za-z0-9._/-]+");
    private static final Pattern COMPOSE_FILE = Pattern.compile("(?:docker-)?compose(?:\\.[A-Za-z0-9_-]+)?\\.ya?ml");
    private static final Map<String, Language> LANGUAGES = Map.ofEntries(
            entry("java", Language.JAVA), entry("kt", Language.KOTLIN), entry("kts", Language.KOTLIN),
            entry("groovy", Language.GROOVY), entry("scala", Language.SCALA),
            entry("js", Language.JAVASCRIPT), entry("jsx", Language.JAVASCRIPT), entry("mjs", Language.JAVASCRIPT),
            entry("cjs", Language.JAVASCRIPT), entry("ts", Language.TYPESCRIPT), entry("tsx", Language.TYPESCRIPT),
            entry("mts", Language.TYPESCRIPT), entry("cts", Language.TYPESCRIPT), entry("vue", Language.VUE),
            entry("py", Language.PYTHON), entry("go", Language.GO), entry("rs", Language.RUST),
            entry("c", Language.C), entry("h", Language.C), entry("cc", Language.CPP), entry("cpp", Language.CPP),
            entry("cxx", Language.CPP), entry("hpp", Language.CPP), entry("cs", Language.CSHARP),
            entry("rb", Language.RUBY), entry("php", Language.PHP), entry("swift", Language.SWIFT),
            entry("sh", Language.SHELL), entry("bash", Language.SHELL), entry("ps1", Language.SHELL),
            entry("dart", Language.DART), entry("sql", Language.SQL), entry("html", Language.HTML),
            entry("css", Language.CSS));

    private RepositoryScanner() {
    }

    static RepositorySnapshot scan(Repository repository, ObjectId commit, String defaultBranch, ImportBudget budget)
            throws IOException {
        int entries = 0;
        int files = 0;
        long bytes = 0;
        Map<Language, Integer> languages = new EnumMap<>(Language.class);
        Map<ProjectFileKind, Integer> projectFileCounts = new EnumMap<>(ProjectFileKind.class);
        List<ProjectFile> projectFiles = new ArrayList<>();
        JavaSnapshotAnalyzer javaSource = new JavaSnapshotAnalyzer();
        DependencySnapshotAnalyzer dependencies = new DependencySnapshotAnalyzer();
        try (RevWalk revisions = new RevWalk(repository);
             TreeWalk tree = new TreeWalk(repository);
             ObjectReader objects = repository.newObjectReader()) {
            tree.addTree(revisions.parseCommit(commit).getTree());
            while (tree.next()) {
                budget.requireTime();
                if (++entries > MAX_TREE_ENTRIES || tree.getDepth() > MAX_DEPTH || tree.getPathLength() > 1024) {
                    throw new RepositoryImportException(IMPORT_LIMIT_EXCEEDED);
                }
                if (tree.isSubtree()) {
                    tree.enterSubtree();
                    continue;
                }
                FileMode mode = tree.getFileMode(0);
                if (mode != FileMode.REGULAR_FILE && mode != FileMode.EXECUTABLE_FILE) {
                    continue;
                }
                ObjectId objectId = tree.getObjectId(0);
                long blobSize = objects.getObjectSize(objectId, Constants.OBJ_BLOB);
                bytes += blobSize;
                if (++files > MAX_FILES || bytes > MAX_SNAPSHOT_BYTES) {
                    throw new RepositoryImportException(IMPORT_LIMIT_EXCEEDED);
                }
                String path = tree.getPathString();
                Language language = classify(path, languages, projectFileCounts, projectFiles);
                if (language == Language.JAVA) {
                    javaSource.visit(safeDisplayPath(path) ? path : null, blobSize, () -> objects
                            .open(objectId, Constants.OBJ_BLOB).getCachedBytes(JavaSourceAnalyzer.MAX_FILE_BYTES));
                }
                if (DependencySnapshotAnalyzer.supports(path)) {
                    dependencies.visit(safeDisplayPath(path) ? path : null, blobSize, () -> objects
                            .open(objectId, Constants.OBJ_BLOB).getCachedBytes(DependencySnapshotAnalyzer.MAX_MANIFEST_BYTES));
                }
            }
        }
        budget.requireTime();
        int classifiedFiles = projectFileCounts.values().stream().mapToInt(Integer::intValue).sum();
        var metadata = new RepositoryMetadata(commit.name(), defaultBranch, files, bytes, languages, projectFileCounts,
                projectFiles, classifiedFiles > projectFiles.size());
        var graph = dependencies.finish();
        budget.requireTime();
        var analyzedSource = javaSource.finish();
        budget.requireTime();
        var execution = ExecutionFlowAnalyzer.analyze(analyzedSource.source(), analyzedSource.architecture());
        budget.requireTime();
        return new RepositorySnapshot(metadata, analyzedSource.source(), graph, analyzedSource.architecture(), execution);
    }

    private static Language classify(String path, Map<Language, Integer> languages,
                                     Map<ProjectFileKind, Integer> projectFileCounts, List<ProjectFile> projectFiles) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        ProjectFileKind kind = classifyProjectFile(name);
        if (kind != null) {
            projectFileCounts.merge(kind, 1, Integer::sum);
            if (projectFiles.size() < MAX_PROJECT_FILES && safeDisplayPath(path)) {
                projectFiles.add(new ProjectFile(kind, path));
            }
            return null;
        }
        int extension = name.lastIndexOf('.');
        Language language = extension > 0
                ? LANGUAGES.get(name.substring(extension + 1).toLowerCase(Locale.ROOT)) : null;
        if (language != null) {
            languages.merge(language, 1, Integer::sum);
        }
        return language;
    }

    private static boolean safeDisplayPath(String path) {
        return SAFE_DISPLAY_PATH.matcher(path).matches() && !path.startsWith("/")
                && Arrays.stream(path.split("/")).noneMatch(part -> part.equals(".") || part.equals(".."));
    }

    private static ProjectFileKind classifyProjectFile(String name) {
        return switch (name) {
            case "pom.xml" -> ProjectFileKind.MAVEN;
            case "build.gradle", "build.gradle.kts" -> ProjectFileKind.GRADLE_BUILD;
            case "settings.gradle", "settings.gradle.kts" -> ProjectFileKind.GRADLE_SETTINGS;
            case "package.json" -> ProjectFileKind.NPM;
            default -> {
                if (name.equals("Dockerfile") || name.startsWith("Dockerfile.")) {
                    yield ProjectFileKind.DOCKERFILE;
                }
                yield COMPOSE_FILE.matcher(name).matches() ? ProjectFileKind.DOCKER_COMPOSE : null;
            }
        };
    }
}
