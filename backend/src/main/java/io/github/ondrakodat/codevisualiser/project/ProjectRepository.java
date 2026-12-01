package io.github.ondrakodat.codevisualiser.project;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface ProjectRepository extends JpaRepository<Project, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO projects (id, repository_url, created_at, updated_at)
            VALUES (:id, :repositoryUrl, :timestamp, :timestamp)
            ON CONFLICT ON CONSTRAINT uk_projects_repository_url DO NOTHING
            """, nativeQuery = true)
    int insert(UUID id, String repositoryUrl, Instant timestamp);
}
