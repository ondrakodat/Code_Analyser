package io.github.ondrakodat.codevisualiser.repository;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;

public record RepositorySnapshot(RepositoryMetadata metadata, JavaSourceAnalysis javaSource,
                                 DependencyAnalysis dependencies, ArchitectureAnalysis architecture,
                                 ExecutionFlow executionFlow) {
}
