package io.github.ondrakodat.codevisualiser.project;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "projects")
class Project {

    @Id
    private UUID id;

    @Column(name = "repository_url", nullable = false, length = RepositoryUrl.MAX_LENGTH)
    private String repositoryUrl;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Project() {
    }

    UUID id() {
        return id;
    }

    String repositoryUrl() {
        return repositoryUrl;
    }

    Instant createdAt() {
        return createdAt;
    }

    Instant updatedAt() {
        return updatedAt;
    }
}
