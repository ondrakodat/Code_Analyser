package io.github.ondrakodat.codevisualiser.architecture;

import io.github.ondrakodat.codevisualiser.source.JavaNames;

import java.util.Map;
import java.util.Set;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.EvidenceKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.JavaType;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.TypeKind;

import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.COMPONENT;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.CONFIGURATION;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.CONTROLLER;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.ENTITY;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.OTHER;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.PERSISTENCE_MODEL;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.REPOSITORY;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.SERVICE;
import static java.util.Map.entry;

final class LayerClassifier {

    static final String WEB = "org.springframework.web.bind.annotation.";
    static final String REST_CONTROLLER = WEB + "RestController";
    private static final String STEREOTYPE = "org.springframework.stereotype.";
    private static final String DATA = "org.springframework.data.";
    private static final Map<String, ArchitectureLayer> STEREOTYPES = Map.ofEntries(
            entry(REST_CONTROLLER, CONTROLLER), entry(STEREOTYPE + "Controller", CONTROLLER),
            entry(STEREOTYPE + "Service", SERVICE), entry(STEREOTYPE + "Repository", REPOSITORY),
            entry(DATA + "repository.RepositoryDefinition", REPOSITORY),
            entry("jakarta.persistence.Entity", ENTITY), entry("javax.persistence.Entity", ENTITY),
            entry("jakarta.persistence.Embeddable", PERSISTENCE_MODEL), entry("javax.persistence.Embeddable", PERSISTENCE_MODEL),
            entry("jakarta.persistence.MappedSuperclass", PERSISTENCE_MODEL),
            entry("javax.persistence.MappedSuperclass", PERSISTENCE_MODEL),
            entry("org.springframework.context.annotation.Configuration", CONFIGURATION),
            entry("org.springframework.boot.autoconfigure.SpringBootApplication", CONFIGURATION),
            entry("org.springframework.boot.SpringBootConfiguration", CONFIGURATION),
            entry(STEREOTYPE + "Component", COMPONENT));
    private static final Set<String> SPRING_DATA_BASES = Set.of(
            DATA + "repository.Repository", DATA + "repository.CrudRepository", DATA + "repository.ListCrudRepository",
            DATA + "repository.PagingAndSortingRepository", DATA + "repository.ListPagingAndSortingRepository",
            DATA + "repository.reactive.ReactiveCrudRepository", DATA + "jpa.repository.JpaRepository",
            DATA + "mongodb.repository.MongoRepository", DATA + "mongodb.repository.ReactiveMongoRepository",
            DATA + "r2dbc.repository.R2dbcRepository");
    private static final Map<String, ArchitectureLayer> CONVENTIONS = Map.ofEntries(
            entry("controller", CONTROLLER), entry("controllers", CONTROLLER), entry("service", SERVICE),
            entry("services", SERVICE), entry("repository", REPOSITORY), entry("repositories", REPOSITORY),
            entry("entity", PERSISTENCE_MODEL), entry("entities", PERSISTENCE_MODEL),
            entry("config", CONFIGURATION), entry("configuration", CONFIGURATION));

    private LayerClassifier() {
    }

    static Evidence classify(JavaSourceFile file, JavaType type) {
        Evidence stereotype = null;
        for (String annotation : type.annotations()) {
            String qualified = JavaNames.resolve(annotation, file, STEREOTYPES.keySet());
            if (qualified != null) {
                var match = new Evidence(STEREOTYPES.get(qualified), EvidenceKind.SPRING_OR_JPA_ANNOTATION, qualified);
                if (match.layer() != COMPONENT) {
                    return match;
                }
                stereotype = match;
            }
        }
        if (type.kind() == TypeKind.INTERFACE) {
            for (String declared : type.extendsTypes()) {
                int generic = declared.indexOf('<');
                String name = generic < 0 ? declared : declared.substring(0, generic);
                String qualified = JavaNames.resolve(name, file, SPRING_DATA_BASES);
                if (qualified != null) {
                    return new Evidence(REPOSITORY, EvidenceKind.SPRING_DATA_SUPERTYPE, qualified);
                }
            }
        }
        if (stereotype != null) {
            return stereotype;
        }
        String[] segments = file.packageName().split("\\.");
        for (int i = segments.length - 1; i >= 0; i--) {
            ArchitectureLayer layer = CONVENTIONS.get(segments[i]);
            if (layer != null) {
                return new Evidence(layer, EvidenceKind.PACKAGE_CONVENTION, segments[i]);
            }
        }
        return new Evidence(OTHER, EvidenceKind.UNCLASSIFIED, null);
    }

    record Evidence(ArchitectureLayer layer, EvidenceKind kind, String detail) {
    }
}
