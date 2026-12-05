package io.github.ondrakodat.codevisualiser.architecture;

import io.github.ondrakodat.codevisualiser.source.JavaNames;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Component;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.EvidenceKind;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Finding;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.FindingCode;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Relationship;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.FieldKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.JavaType;

import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.CONTROLLER;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.REPOSITORY;
import static io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer.SERVICE;

final class ArchitectureQuality {

    private static final int MAX_FINDINGS = 500;
    private static final Set<String> INJECTION = Set.of("org.springframework.beans.factory.annotation.Autowired",
            "jakarta.inject.Inject", "javax.inject.Inject", "jakarta.annotation.Resource", "javax.annotation.Resource");
    private final List<Finding> findings = new ArrayList<>();
    private boolean truncated;

    void inspectFields(JavaSourceFile file, JavaType type, Component component) {
        for (var field : type.fields()) {
            if (field.kind() == FieldKind.FIELD && field.annotations().stream()
                    .anyMatch(annotation -> JavaNames.resolve(annotation, file, INJECTION) != null)) {
                add(new Finding(FindingCode.FIELD_INJECTION, component.id(), null, field.position(), field.name(),
                        "A field declares injection. Constructor parameters can make required dependencies explicit."));
            }
        }
    }

    void inspectRelationships(Map<String, Component> components, List<Relationship> relationships) {
        Set<ComponentPair> reported = new HashSet<>();
        for (Relationship edge : relationships) {
            Component from = components.get(edge.fromComponentId());
            Component to = components.get(edge.toComponentId());
            if (explicitLayer(from) && explicitLayer(to) && unusualDirection(from.layer(), to.layer())
                    && reported.add(new ComponentPair(from.id(), to.id()))) {
                add(new Finding(FindingCode.LAYER_DIRECTION, from.id(), to.id(), edge.position(),
                        edge.kind().name(), "A " + layerName(from) + " declares a dependency on a " + layerName(to)
                        + ". Review whether this dependency belongs across these layers."));
            }
        }
    }

    void inspectEndpoints(Map<String, Component> components, List<HttpEndpoint> endpoints) {
        Map<Route, HttpEndpoint> first = new HashMap<>();
        for (HttpEndpoint endpoint : endpoints) {
            if (endpoint.path() == null || endpoint.conditional() || endpoint.method() == HttpEndpoint.Method.UNKNOWN) {
                continue;
            }
            String root = sourceRoot(components.get(endpoint.componentId()).path());
            var route = new Route(root, endpoint.method(), endpoint.path());
            HttpEndpoint previous = first.putIfAbsent(route, endpoint);
            if (previous != null && !previous.equals(endpoint)) {
                add(new Finding(FindingCode.DUPLICATE_HTTP_MAPPING, endpoint.componentId(), previous.componentId(),
                        endpoint.position(), endpoint.method() + " " + endpoint.path(),
                        "More than one handler in this source tree declares the same HTTP method and path."));
            }
        }
    }

    private static String sourceRoot(String path) {
        for (String directory : List.of("src/main/java/", "src/test/java/")) {
            if (path.startsWith(directory)) {
                return directory;
            }
            int index = path.indexOf("/" + directory);
            if (index >= 0) {
                return path.substring(0, index + 1 + directory.length());
            }
        }
        return "";
    }

    private static boolean explicitLayer(Component component) {
        return component.evidenceKind() == EvidenceKind.SPRING_OR_JPA_ANNOTATION
                || component.evidenceKind() == EvidenceKind.SPRING_DATA_SUPERTYPE;
    }

    private static boolean unusualDirection(ArchitectureLayer source, ArchitectureLayer target) {
        return switch (source) {
            case CONTROLLER -> target == REPOSITORY;
            case SERVICE -> target == CONTROLLER;
            case REPOSITORY -> target == CONTROLLER || target == SERVICE;
            case ENTITY, PERSISTENCE_MODEL -> target == CONTROLLER || target == SERVICE || target == REPOSITORY;
            default -> false;
        };
    }

    private static String layerName(Component component) {
        return component.layer().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    private void add(Finding finding) {
        if (findings.size() >= MAX_FINDINGS) {
            truncated = true;
        } else {
            findings.add(finding);
        }
    }

    List<Finding> findings() {
        return List.copyOf(findings);
    }

    boolean truncated() {
        return truncated;
    }

    private record ComponentPair(String from, String to) {
    }

    private record Route(String sourceRoot, HttpEndpoint.Method method, String path) {
    }
}
