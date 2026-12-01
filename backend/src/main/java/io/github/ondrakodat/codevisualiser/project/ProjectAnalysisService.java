package io.github.ondrakodat.codevisualiser.project;

import java.util.UUID;

import io.github.ondrakodat.codevisualiser.repository.ImportDestinationPolicy;
import org.springframework.stereotype.Service;

@Service
class ProjectAnalysisService {

    private final ProjectService projects;
    private final AnalysisRunStore runs;
    private final ImportDestinationPolicy destinations;

    ProjectAnalysisService(ProjectService projects, AnalysisRunStore runs, ImportDestinationPolicy destinations) {
        this.projects = projects;
        this.runs = runs;
        this.destinations = destinations;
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

    static final class AnalysisNotFoundException extends RuntimeException {
    }
}
