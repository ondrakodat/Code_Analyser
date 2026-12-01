package io.github.ondrakodat.codevisualiser.repository;

import java.util.List;
import java.util.Map;

public record RepositoryMetadata(String commitId, String defaultBranch, int fileCount, long totalFileBytes,
                                 Map<Language, Integer> languages, Map<ProjectFileKind, Integer> projectFileCounts,
                                 List<ProjectFile> projectFiles, boolean projectFilesTruncated) {

    public RepositoryMetadata {
        languages = Map.copyOf(languages);
        projectFileCounts = Map.copyOf(projectFileCounts);
        projectFiles = List.copyOf(projectFiles);
    }

    public record ProjectFile(ProjectFileKind kind, String path) {
    }

    public enum ProjectFileKind {
        MAVEN, GRADLE_BUILD, GRADLE_SETTINGS, NPM, DOCKERFILE, DOCKER_COMPOSE
    }

    public enum Language {
        JAVA, KOTLIN, GROOVY, SCALA, JAVASCRIPT, TYPESCRIPT, VUE, PYTHON, GO, RUST, C, CPP, CSHARP,
        RUBY, PHP, SWIFT, SHELL, DART, SQL, HTML, CSS
    }
}
