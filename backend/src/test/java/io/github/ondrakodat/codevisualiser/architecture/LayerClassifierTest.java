package io.github.ondrakodat.codevisualiser.architecture;

import java.nio.charset.StandardCharsets;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.EvidenceKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import org.junit.jupiter.api.Test;

import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.CONFIGURATION;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.CONTROLLER;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.ENTITY;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.OTHER;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.PERSISTENCE_MODEL;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.REPOSITORY;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.SERVICE;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LayerClassifierTest {

    @Test
    void recognizesImportedAndQualifiedSpringAndPersistenceTypes() {
        JavaSourceFile file = source("""
                package fixture;
                import jakarta.persistence.*;
                import org.springframework.data.jpa.repository.*;
                import org.springframework.stereotype.Service;
                import org.springframework.web.bind.annotation.RestController;

                @RestController class Web {}
                @Service class Business {}
                @org.springframework.stereotype.Repository class Store {}
                interface Owners extends JpaRepository<Owner, Long> {}
                @Entity class Owner {}
                @MappedSuperclass class Base {}
                @javax.persistence.Embeddable class Address {}
                @org.springframework.boot.autoconfigure.SpringBootApplication class Main {}
                """);
        assertEquals(CONTROLLER, evidence(file, "Web").layer());
        assertEquals(SERVICE, evidence(file, "Business").layer());
        assertEquals(REPOSITORY, evidence(file, "Store").layer());
        assertEquals(REPOSITORY, evidence(file, "Owners").layer());
        assertEquals(EvidenceKind.SPRING_DATA_SUPERTYPE, evidence(file, "Owners").kind());
        assertEquals(ENTITY, evidence(file, "Owner").layer());
        assertEquals(PERSISTENCE_MODEL, evidence(file, "Base").layer());
        assertEquals(PERSISTENCE_MODEL, evidence(file, "Address").layer());
        assertEquals(CONFIGURATION, evidence(file, "Main").layer());
    }

    @Test
    void distinguishesPackageHintsFromFrameworkAnnotationsAndLocalNames() {
        var foreign = source("""
                package fixture;
                import other.framework.Service;
                @Service class Foreign {}
                class NamedController {}
                """);
        assertEquals(OTHER, evidence(foreign, "Foreign").layer());
        assertEquals(OTHER, evidence(foreign, "NamedController").layer());
        var local = source("""
                package fixture;
                import org.springframework.stereotype.*;
                @interface Service {}
                @Service class Local {}
                """);
        assertEquals(OTHER, evidence(local, "Local").layer());
        var conventional = source("package fixture.service.orders; class OrderMapper {}");
        var hint = evidence(conventional, "OrderMapper");
        assertEquals(SERVICE, hint.layer());
        assertEquals(EvidenceKind.PACKAGE_CONVENTION, hint.kind());
    }

    private static JavaSourceFile source(String text) {
        return new JavaSourceAnalyzer().analyze("Fixture.java", text.getBytes(StandardCharsets.UTF_8)).file();
    }

    private static LayerClassifier.Evidence evidence(JavaSourceFile file, String name) {
        return LayerClassifier.classify(file, file.types().stream().filter(type -> type.name().equals(name))
                .findFirst().orElseThrow());
    }
}
