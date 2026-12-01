package io.github.ondrakodat.codevisualiser.dependency;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Coverage;

public final class DependencySnapshotAnalyzer {

    public static final int MAX_MANIFEST_BYTES = 128 * 1024;
    static final int MAX_MANIFESTS = 120;
    private static final long MAX_TOTAL_MANIFEST_BYTES = 4L * 1024 * 1024;
    private static final int MAX_DECLARATIONS = 2_000;
    private static final int MAX_PROJECT_INCLUDES = 300;

    private final Map<String, MavenManifest> poms = new HashMap<>();
    private final List<GradleScript.Build> gradleBuilds = new ArrayList<>();
    private final List<GradleScript.Settings> gradleSettings = new ArrayList<>();
    private final Map<String, GradleCatalog> catalogs = new HashMap<>();
    private int discovered;
    private int attempted;
    private int invalid;
    private int skipped;
    private long manifestBytes;

    public static boolean supports(String path) {
        return switch (ManifestValues.filename(path)) {
            case "pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts" -> true;
            case "libs.versions.toml" -> path.equals("gradle/libs.versions.toml")
                    || path.endsWith("/gradle/libs.versions.toml");
            default -> false;
        };
    }

    public void visit(String path, long size, ManifestReader reader) throws IOException {
        discovered++;
        if (path == null || size > MAX_MANIFEST_BYTES || attempted >= MAX_MANIFESTS
                || manifestBytes + size > MAX_TOTAL_MANIFEST_BYTES) {
            skipped++;
            return;
        }
        attempted++;
        manifestBytes += size;
        byte[] content = reader.read();
        try {
            if (!collect(path, content)) {
                skipped++;
            }
        } catch (IOException | StackOverflowError exception) {
            invalid++;
        }
    }

    private boolean collect(String path, byte[] input) throws IOException {
        return switch (ManifestValues.filename(path)) {
            case "pom.xml" -> {
                MavenManifest manifest = MavenManifest.parse(path, input);
                boolean fits = manifest.dependencies().size() + manifest.managedDependencies().size()
                        + manifest.properties().size() + manifest.modules().size() <= MAX_DECLARATIONS;
                if (fits) {
                    poms.put(path, manifest);
                }
                yield fits;
            }
            case "build.gradle", "build.gradle.kts" -> {
                GradleScript.Build build = GradleScript.parseBuild(path, input);
                boolean fits = build.dependencies().size() <= MAX_DECLARATIONS;
                if (fits) {
                    gradleBuilds.add(build);
                }
                yield fits;
            }
            case "settings.gradle", "settings.gradle.kts" -> {
                GradleScript.Settings settings = GradleScript.parseSettings(path, input);
                boolean fits = settings.includes().size() <= MAX_PROJECT_INCLUDES;
                if (fits) {
                    gradleSettings.add(settings);
                }
                yield fits;
            }
            default -> {
                GradleCatalog catalog = GradleCatalog.parse(input);
                boolean fits = catalog.libraries().size() <= MAX_DECLARATIONS;
                if (fits) {
                    catalogs.put(path, catalog);
                }
                yield fits;
            }
        };
    }

    public DependencyAnalysis finish() {
        List<BuildModule> modules = new ArrayList<>(new MavenModel(poms).modules());
        modules.addAll(new GradleModel(gradleBuilds, gradleSettings, catalogs).modules());
        return DependencyGraph.build(modules, new Coverage(discovered, discovered - invalid - skipped, invalid, skipped,
                skipped != 0));
    }

    @FunctionalInterface
    public interface ManifestReader {
        byte[] read() throws IOException;
    }
}
