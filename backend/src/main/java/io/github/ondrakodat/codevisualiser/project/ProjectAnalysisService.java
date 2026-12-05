package io.github.ondrakodat.codevisualiser.project;

import java.util.UUID;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow;
import io.github.ondrakodat.codevisualiser.repository.ImportDestinationPolicy;
import org.springframework.stereotype.Service;

@Service
class ProjectAnalysisService {

    private final ProjectService projects;
    private final AnalysisRunStore runs;
    private final ImportDestinationPolicy destinations;
    private final JavaSourceStore javaSources;
    private final DependencyStore dependencies;
    private final ArchitectureStore architectures;
    private final ExecutionFlowStore executionFlows;

    ProjectAnalysisService(ProjectService projects, AnalysisRunStore runs, ImportDestinationPolicy destinations,
                           JavaSourceStore javaSources, DependencyStore dependencies, ArchitectureStore architectures,
                           ExecutionFlowStore executionFlows) {
        this.projects = projects;
        this.runs = runs;
        this.destinations = destinations;
        this.javaSources = javaSources;
        this.dependencies = dependencies;
        this.architectures = architectures;
        this.executionFlows = executionFlows;
    }

    AnalysisRun requestImport(UUID projectId) {
        destinations.requireAllowedUrl(projects.get(projectId).repositoryUrl());
        return runs.queue(projectId);
    }

    AnalysisRun get(UUID projectId, UUID analysisId) {
        projects.get(projectId);
        return runs.find(projectId, analysisId).orElseThrow(AnalysisNotFoundException::new);
    }

    AnalysisRunStore.AnalysisPage list(UUID projectId, int page, int size) {
        ProjectService.requireValidPage(page, size);
        projects.get(projectId);
        return runs.list(projectId, page, size);
    }

    JavaSourceStore.SourcePage javaSource(UUID projectId, UUID analysisId, int page, int size) {
        ProjectService.requireValidPage(page, size);
        get(projectId, analysisId);
        return javaSources.find(analysisId, page, size).orElseThrow(JavaSourceUnavailableException::new);
    }

    DependencyAnalysis dependencies(UUID projectId, UUID analysisId) {
        get(projectId, analysisId);
        return dependencies.find(analysisId).orElseThrow(DependencyAnalysisUnavailableException::new);
    }

    ArchitectureAnalysis architecture(UUID projectId, UUID analysisId) {
        get(projectId, analysisId);
        return architectures.find(analysisId).orElseThrow(ArchitectureUnavailableException::new);
    }

    ExecutionFlow execution(UUID projectId, UUID analysisId) {
        get(projectId, analysisId);
        return executionFlows.find(analysisId).orElseThrow(ExecutionFlowUnavailableException::new);
    }

    static final class AnalysisNotFoundException extends RuntimeException {
    }

    static final class JavaSourceUnavailableException extends RuntimeException {
    }

    static final class DependencyAnalysisUnavailableException extends RuntimeException {
    }

    static final class ArchitectureUnavailableException extends RuntimeException {
    }

    static final class ExecutionFlowUnavailableException extends RuntimeException {
    }
}
