package io.github.ondrakodat.codevisualiser.dependency;

import java.util.List;

public record DependencyAnalysis(Coverage coverage, List<Module> modules, List<Dependency> dependencies,
                                 List<ModuleLink> moduleLinks, List<List<String>> cycles) {

    public record Coverage(int discoveredManifests, int parsedManifests, int invalidManifests, int skippedManifests,
                           boolean truncated) {
    }

    public record Module(String id, BuildTool tool, String directory, String manifestPath, String group, String name,
                         String version) {
    }

    public record Dependency(String fromModuleId, String toModuleId, TargetKind targetKind, String group, String name,
                             String version, VersionSource versionSource, String configuration, String reference,
                             boolean platform, String artifactType, String classifier) {
    }

    public record ModuleLink(String fromModuleId, String toModuleId, LinkKind kind) {
    }

    public enum BuildTool { MAVEN, GRADLE }

    public enum TargetKind { INTERNAL, EXTERNAL, UNRESOLVED }

    public enum VersionSource { DECLARED, PROPERTY, MANAGED, CATALOG, MODULE, UNKNOWN }

    public enum LinkKind { AGGREGATES, INCLUDES, INHERITS }
}
