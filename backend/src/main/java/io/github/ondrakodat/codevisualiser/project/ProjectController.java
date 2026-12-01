package io.github.ondrakodat.codevisualiser.project;

import java.net.URI;
import java.util.UUID;

import io.github.ondrakodat.codevisualiser.project.ProjectService.ProjectDetails;
import io.github.ondrakodat.codevisualiser.project.ProjectService.ProjectPage;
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

    ProjectController(ProjectService projects) {
        this.projects = projects;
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
