package io.github.ondrakodat.codevisualiser.dependency;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.ondrakodat.codevisualiser.dependency.BuildModule.Request;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.BuildTool;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Coverage;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Dependency;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.LinkKind;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Module;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.ModuleLink;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.TargetKind;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource;

final class DependencyGraph {

    static final int MAX_MODULES = 150;
    static final int MAX_DEPENDENCIES = 2_000;
    private static final int MAX_MODULE_LINKS = 500;

    private DependencyGraph() {
    }

    static DependencyAnalysis build(List<BuildModule> allModules, Coverage coverage) {
        List<BuildModule> included = allModules.stream().sorted(Comparator.comparing(model -> model.module().id()))
                .limit(MAX_MODULES).toList();
        List<Module> modules = included.stream().map(BuildModule::module).toList();
        Set<String> ids = modules.stream().map(Module::id).collect(Collectors.toSet());
        Map<Coordinates, List<Module>> mavenModules = new HashMap<>();
        Map<GradleProject, Module> gradleProjects = new HashMap<>();
        for (BuildModule model : included) {
            Module module = model.module();
            if (module.tool() == BuildTool.MAVEN && module.group() != null && module.name() != null) {
                mavenModules.computeIfAbsent(new Coordinates(module.group(), module.name()), unused -> new ArrayList<>())
                        .add(module);
            } else if (module.tool() == BuildTool.GRADLE) {
                gradleProjects.put(new GradleProject(model.gradleRoot(), model.gradlePath()), module);
            }
        }

        Set<Dependency> dependencies = new LinkedHashSet<>();
        Set<ModuleLink> moduleLinks = new LinkedHashSet<>();
        for (BuildModule model : included) {
            if (dependencies.size() <= MAX_DEPENDENCIES) {
                for (Request request : model.requests()) {
                    dependencies.add(dependency(model, request, mavenModules, gradleProjects));
                    if (dependencies.size() > MAX_DEPENDENCIES) {
                        break;
                    }
                }
            }
            LinkKind childKind = model.module().tool() == BuildTool.MAVEN ? LinkKind.AGGREGATES : LinkKind.INCLUDES;
            model.children().stream().filter(ids::contains)
                    .forEach(child -> moduleLinks.add(new ModuleLink(model.module().id(), child, childKind)));
            if (model.parentId() != null && ids.contains(model.parentId())) {
                moduleLinks.add(new ModuleLink(model.module().id(), model.parentId(), LinkKind.INHERITS));
            }
        }

        boolean truncated = coverage.truncated() || included.size() < allModules.size()
                || dependencies.size() > MAX_DEPENDENCIES || moduleLinks.size() > MAX_MODULE_LINKS;
        var measured = new Coverage(coverage.discoveredManifests(), coverage.parsedManifests(), coverage.invalidManifests(),
                coverage.skippedManifests(), truncated);
        List<Dependency> edges = dependencies.stream().limit(MAX_DEPENDENCIES).toList();
        return new DependencyAnalysis(measured, modules, edges, moduleLinks.stream().limit(MAX_MODULE_LINKS).toList(),
                DependencyCycles.detect(modules, edges));
    }

    private static Dependency dependency(BuildModule owner, Request request,
                                         Map<Coordinates, List<Module>> mavenModules,
                                         Map<GradleProject, Module> gradleProjects) {
        Module target = null;
        boolean hasCoordinates = request.group() != null && request.name() != null;
        boolean ambiguous = false;
        if (request.projectPath() != null) {
            target = gradleProjects.get(new GradleProject(owner.gradleRoot(), request.projectPath()));
        } else if (hasCoordinates && owner.module().tool() == BuildTool.MAVEN) {
            List<Module> candidates = mavenModules.getOrDefault(new Coordinates(request.group(), request.name()), List.of())
                    .stream().filter(candidate -> request.version() == null || request.version().equals(candidate.version()))
                    .toList();
            if (candidates.size() == 1) {
                target = candidates.getFirst();
            } else {
                ambiguous = candidates.size() > 1;
            }
        }
        TargetKind kind = target != null ? TargetKind.INTERNAL
                : hasCoordinates && !ambiguous ? TargetKind.EXTERNAL : TargetKind.UNRESOLVED;
        String version = request.version();
        VersionSource source = request.versionSource();
        if (version == null && target != null && target.version() != null) {
            version = target.version();
            source = VersionSource.MODULE;
        }
        String reference = request.projectPath() != null ? request.projectPath() : request.catalogAlias();
        return new Dependency(owner.module().id(), target == null ? null : target.id(), kind,
                target == null ? request.group() : target.group(), target == null ? request.name() : target.name(),
                version, source, request.configuration(), reference, request.platform(), request.artifactType(),
                request.classifier());
    }

    private record Coordinates(String group, String name) {
    }

    private record GradleProject(String root, String path) {
    }
}
