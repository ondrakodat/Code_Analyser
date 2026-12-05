package io.github.ondrakodat.codevisualiser.project;

import java.net.URI;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow;
import io.github.ondrakodat.codevisualiser.project.ProjectService.ProjectDetails;
import io.github.ondrakodat.codevisualiser.project.ProjectService.ProjectPage;
import io.github.ondrakodat.codevisualiser.repository.RepositoryImportException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping(ProjectController.PATH)
class ProjectController {

    static final String PATH = "/api/v1/projects";

    private final ProjectService projects;
    private final ProjectAnalysisService analyses;

    ProjectController(ProjectService projects, ProjectAnalysisService analyses) {
        this.projects = projects;
        this.analyses = analyses;
    }

    @PostMapping
    ResponseEntity<ProjectDetails> register(@RequestBody RegisterProject request) {
        ProjectDetails project = projects.register(request.repositoryUrl());
        return ResponseEntity.created(URI.create(PATH + "/" + project.id())).body(project);
    }

    @GetMapping("/{projectId}")
    ProjectDetails get(@PathVariable UUID projectId) {
        return projects.get(projectId);
    }

    @GetMapping
    ProjectPage list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return projects.list(page, size);
    }

    @PostMapping("/{projectId}/analyses")
    ResponseEntity<AnalysisRun> requestAnalysis(@PathVariable UUID projectId) {
        AnalysisRun analysis = analyses.requestImport(projectId);
        URI location = URI.create(PATH + "/" + projectId + "/analyses/" + analysis.id());
        return ResponseEntity.accepted().location(location).body(analysis);
    }

    @GetMapping("/{projectId}/analyses")
    AnalysisRunStore.AnalysisPage listAnalyses(@PathVariable UUID projectId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return analyses.list(projectId, page, size);
    }

    @GetMapping("/{projectId}/analyses/{analysisId}")
    AnalysisRun getAnalysis(@PathVariable UUID projectId, @PathVariable UUID analysisId) {
        return analyses.get(projectId, analysisId);
    }

    @GetMapping("/{projectId}/analyses/{analysisId}/java")
    JavaSourceStore.SourcePage getJavaSource(@PathVariable UUID projectId, @PathVariable UUID analysisId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return analyses.javaSource(projectId, analysisId, page, size);
    }

    @GetMapping("/{projectId}/analyses/{analysisId}/dependencies")
    DependencyAnalysis getDependencies(@PathVariable UUID projectId, @PathVariable UUID analysisId) {
        return analyses.dependencies(projectId, analysisId);
    }

    @GetMapping("/{projectId}/analyses/{analysisId}/architecture")
    ArchitectureAnalysis getArchitecture(@PathVariable UUID projectId, @PathVariable UUID analysisId) {
        return analyses.architecture(projectId, analysisId);
    }

    @GetMapping("/{projectId}/analyses/{analysisId}/execution")
    ExecutionFlow getExecution(@PathVariable UUID projectId, @PathVariable UUID analysisId) {
        return analyses.execution(projectId, analysisId);
    }

    @ExceptionHandler(RepositoryUrl.InvalidRepositoryUrlException.class)
    ProblemDetail invalidRepositoryUrl() {
        return problem(HttpStatus.BAD_REQUEST, "invalid_repository_url", "Provide a valid HTTPS repository URL.");
    }

    @ExceptionHandler(ProjectService.DuplicateProjectException.class)
    ProblemDetail duplicateProject() {
        return problem(HttpStatus.CONFLICT, "project_already_exists", "This repository is already registered.");
    }

    @ExceptionHandler(ProjectService.ProjectNotFoundException.class)
    ProblemDetail projectNotFound() {
        return problem(HttpStatus.NOT_FOUND, "project_not_found", "The requested project does not exist.");
    }

    @ExceptionHandler(ProjectAnalysisService.AnalysisNotFoundException.class)
    ProblemDetail analysisNotFound() {
        return problem(HttpStatus.NOT_FOUND, "analysis_not_found", "The requested analysis does not exist.");
    }

    @ExceptionHandler(ProjectAnalysisService.JavaSourceUnavailableException.class)
    ProblemDetail javaSourceUnavailable() {
        return problem(HttpStatus.NOT_FOUND, "java_source_unavailable",
                "This analysis run has no stored Java source results.");
    }

    @ExceptionHandler(ProjectAnalysisService.DependencyAnalysisUnavailableException.class)
    ProblemDetail dependencyAnalysisUnavailable() {
        return problem(HttpStatus.NOT_FOUND, "dependency_analysis_unavailable",
                "This analysis run has no stored dependency results.");
    }

    @ExceptionHandler(ProjectAnalysisService.ArchitectureUnavailableException.class)
    ProblemDetail architectureUnavailable() {
        return problem(HttpStatus.NOT_FOUND, "architecture_unavailable",
                "This analysis run has no stored architecture results.");
    }

    @ExceptionHandler(ProjectAnalysisService.ExecutionFlowUnavailableException.class)
    ProblemDetail executionFlowUnavailable() {
        return problem(HttpStatus.NOT_FOUND, "execution_flow_unavailable",
                "This snapshot has no execution flow results. Run a new analysis to generate them.");
    }

    @ExceptionHandler(RepositoryImportException.class)
    ProblemDetail unsupportedImport() {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "repository_not_allowed",
                "The repository URL does not meet the import rules.");
    }

    @ExceptionHandler(AnalysisRunStore.ActiveRunException.class)
    ProblemDetail activeAnalysis() {
        return problem(HttpStatus.CONFLICT, "analysis_already_active",
                "This project already has a queued or running analysis.");
    }

    @ExceptionHandler(AnalysisRunStore.QueueFullException.class)
    ProblemDetail analysisQueueFull() {
        return problem(HttpStatus.TOO_MANY_REQUESTS, "analysis_queue_full", "The import queue is full.");
    }

    @ExceptionHandler(ProjectService.InvalidProjectPageException.class)
    ProblemDetail invalidPage() {
        return problem(HttpStatus.BAD_REQUEST, "invalid_pagination", "Provide a valid page and a size from 1 to 100.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail invalidParameter() {
        return problem(HttpStatus.BAD_REQUEST, "invalid_parameter", "A request parameter has an invalid format.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail invalidBody() {
        return problem(HttpStatus.BAD_REQUEST, "invalid_request_body", "Provide a valid JSON request body.");
    }

    private static ProblemDetail problem(HttpStatus status, String code, String message) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message);
        problem.setProperty("code", code);
        return problem;
    }

    record RegisterProject(String repositoryUrl) {
    }
}
