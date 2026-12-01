package io.github.ondrakodat.codevisualiser.architecture;

import java.util.List;

import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.TypeKind;

public record ArchitectureAnalysis(Coverage coverage, List<Component> components, List<HttpEndpoint> endpoints,
                                   List<Relationship> relationships, List<Finding> findings) {

    public record Coverage(JavaSourceAnalysis.Summary source, int discoveredTypes, boolean truncated) {
    }

    public record Component(String id, String path, String qualifiedName, TypeKind kind, Position position,
                            ArchitectureLayer layer, EvidenceKind evidenceKind, String evidence) {
    }

    public record Relationship(String fromComponentId, String toComponentId, RelationKind kind,
                               String memberName, Position position) {
    }

    public record Finding(FindingCode code, String componentId, String relatedComponentId, Position position,
                          String evidence, String message) {
    }

    public enum EvidenceKind { SPRING_OR_JPA_ANNOTATION, SPRING_DATA_SUPERTYPE, PACKAGE_CONVENTION, UNCLASSIFIED }

    public enum RelationKind { EXTENDS, IMPLEMENTS, FIELD_TYPE, PARAMETER_TYPE, RETURN_TYPE }

    public enum FindingCode { LAYER_DIRECTION, FIELD_INJECTION, DUPLICATE_HTTP_MAPPING }
}
