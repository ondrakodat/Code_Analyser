package io.github.ondrakodat.codevisualiser.project;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProjectService {

    private static final Sort PROJECT_ORDER = Sort.by(Sort.Direction.DESC, "createdAt", "id");
    private static final int MAX_PAGE_SIZE = 100;

    private final ProjectRepository projects;

    ProjectService(ProjectRepository projects) {
        this.projects = projects;
    }

    @Transactional
    ProjectDetails register(String repositoryUrl) {
        String normalizedUrl = RepositoryUrl.normalize(repositoryUrl);
        UUID id = UUID.randomUUID();
        Instant timestamp = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (projects.insert(id, normalizedUrl, timestamp) == 0) {
            throw new DuplicateProjectException();
        }
        return new ProjectDetails(id, normalizedUrl, timestamp, timestamp);
    }

    @Transactional(readOnly = true)
    ProjectDetails get(UUID id) {
        return projects.findById(id)
                .map(ProjectDetails::from)
                .orElseThrow(ProjectNotFoundException::new);
    }

    @Transactional(readOnly = true)
    ProjectPage list(int page, int size) {
        requireValidPage(page, size);
        Page<ProjectDetails> result = projects.findAll(PageRequest.of(page, size, PROJECT_ORDER))
                .map(ProjectDetails::from);
        return new ProjectPage(result.getContent(), page, size, result.getTotalElements(), result.getTotalPages());
    }

    static void requireValidPage(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
            throw new InvalidProjectPageException();
        }
    }

    record ProjectDetails(UUID id, String repositoryUrl, Instant createdAt, Instant updatedAt) {
        static ProjectDetails from(Project project) {
            return new ProjectDetails(project.id(), project.repositoryUrl(), project.createdAt(), project.updatedAt());
        }
    }

    record ProjectPage(List<ProjectDetails> items, int page, int size, long totalElements, int totalPages) {
    }

    static final class DuplicateProjectException extends RuntimeException {
    }

    static final class ProjectNotFoundException extends RuntimeException {
    }

    static final class InvalidProjectPageException extends RuntimeException {
    }
}
