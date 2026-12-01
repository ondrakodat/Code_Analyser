package io.github.ondrakodat.codevisualiser.dependency;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.BuildTool;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Module;

final class GradleModel {

    private final Map<String, GradleScript.Build> builds;
    private final Map<String, GradleScript.Settings> settings;
    private final Map<String, GradleCatalog> catalogs;

    GradleModel(List<GradleScript.Build> builds, List<GradleScript.Settings> settings, Map<String, GradleCatalog> catalogs) {
        this.builds = builds.stream().sorted(Comparator.comparing(GradleScript.Build::path))
                .collect(Collectors.toMap(build -> ManifestValues.directory(build.path()), Function.identity(),
                        (first, ignored) -> first, TreeMap::new));
        this.settings = settings.stream().sorted(Comparator.comparing(GradleScript.Settings::path))
                .collect(Collectors.toMap(item -> ManifestValues.directory(item.path()), Function.identity(),
                        (first, ignored) -> first, TreeMap::new));
        this.catalogs = catalogs;
    }

    List<BuildModule> modules() {
        List<BuildModule> modules = new ArrayList<>();
        Set<String> usedBuilds = new HashSet<>();
        for (var entry : settings.entrySet()) {
            if (modules.size() > DependencyGraph.MAX_MODULES) {
                break;
            }
            describeBuild(entry.getKey(), entry.getValue(), usedBuilds, modules);
        }
        for (var entry : builds.entrySet()) {
            if (modules.size() > DependencyGraph.MAX_MODULES) {
                break;
            }
            String directory = entry.getKey();
            GradleScript.Build build = entry.getValue();
            if (!usedBuilds.contains(directory)) {
                modules.add(module(directory, ":", directory, rootName(directory), build.path(), build, List.of()));
            }
        }
        return modules;
    }

    private void describeBuild(String root, GradleScript.Settings settings, Set<String> usedBuilds,
                               List<BuildModule> modules) {
        Set<String> paths = new TreeSet<>();
        paths.add(":");
        for (String include : settings.includes()) {
            for (String path = include; !path.equals(":"); path = parentPath(path)) {
                paths.add(path);
            }
        }
        Map<String, String> directories = new HashMap<>();
        directories.put(":", root);
        Map<String, List<String>> children = new HashMap<>();
        for (String path : paths) {
            if (!path.equals(":")) {
                String parent = parentPath(path);
                String standard = pathUnder(directories.get(parent), projectName(path));
                directories.put(path, settings.projectDirectories().getOrDefault(path, standard));
                children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(id(root, path));
            }
        }
        for (String path : paths) {
            if (modules.size() > DependencyGraph.MAX_MODULES) {
                break;
            }
            String directory = directories.get(path);
            GradleScript.Build build = builds.get(directory);
            if (build != null) {
                usedBuilds.add(directory);
            }
            String name = path.equals(":") ? settings.rootName() != null ? settings.rootName() : rootName(root)
                    : projectName(path);
            modules.add(module(root, path, directory, name, build == null ? settings.path() : build.path(), build,
                    children.getOrDefault(path, List.of())));
        }
    }

    private BuildModule module(String root, String path, String directory, String name, String manifest,
                               GradleScript.Build build, List<String> children) {
        var module = new Module(id(root, path), BuildTool.GRADLE, directory, manifest,
                build == null ? null : build.group(), name, build == null ? null : build.version());
        GradleCatalog catalog = catalogs.get(pathUnder(root, "gradle/libs.versions.toml"));
        List<BuildModule.Request> requests = build == null ? List.of() : build.dependencies().stream()
                .map(request -> catalog != null && request.catalogAlias() != null ? catalog.resolve(request) : request)
                .toList();
        return new BuildModule(module, requests, List.copyOf(children), null, root, path);
    }

    private static String parentPath(String path) {
        int colon = path.lastIndexOf(':');
        return colon == 0 ? ":" : path.substring(0, colon);
    }

    private static String projectName(String path) {
        return path.substring(path.lastIndexOf(':') + 1);
    }

    private static String rootName(String directory) {
        return directory.isEmpty() ? "root" : ManifestValues.filename(directory);
    }

    private static String id(String root, String path) {
        return "gradle:" + (root.isEmpty() ? "." : root) + path;
    }

    private static String pathUnder(String directory, String name) {
        return directory.isEmpty() ? name : directory + "/" + name;
    }
}
