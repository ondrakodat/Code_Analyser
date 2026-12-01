package io.github.ondrakodat.codevisualiser.dependency;

import java.util.List;

import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.Module;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis.VersionSource;

record BuildModule(Module module, List<Request> requests, List<String> children, String parentId, String gradleRoot,
                   String gradlePath) {

    record Request(String group, String name, String version, VersionSource versionSource, String configuration,
                   String projectPath, String catalogAlias, boolean platform, String artifactType, String classifier) {
    }
}
