package io.github.ondrakodat.codevisualiser.architecture;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Component;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Coverage;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.RelationKind;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Relationship;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.JavaType;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;

public final class ArchitectureAnalyzer {

    public static final int MAX_ENDPOINTS = 500;
    static final int MAX_COMPONENTS = 500;
    private static final int MAX_RELATIONSHIPS = 2_000;
    private static final String IDENTIFIER = "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*";
    private static final Pattern TYPE_NAME = Pattern.compile(IDENTIFIER + "(?:\\." + IDENTIFIER + ")*");

    private ArchitectureAnalyzer() {
    }

    public static ArchitectureAnalysis analyze(JavaSourceAnalysis source, List<HttpEndpoint> mappings,
                                               boolean mappingsTruncated) {
        List<AnalyzedType> retained = new ArrayList<>();
        Map<String, Integer> nameCounts = new HashMap<>();
        Map<String, Component> componentsById = new HashMap<>();
        Map<String, Component> componentsByName = new HashMap<>();
        int discovered = 0;
        var quality = new ArchitectureQuality();

        for (JavaSourceFile file : source.files()) {
            for (JavaType type : file.types()) {
                discovered++;
                nameCounts.merge(type.qualifiedName(), 1, Integer::sum);
                if (retained.size() < MAX_COMPONENTS) {
                    var evidence = LayerClassifier.classify(file, type);
                    var component = new Component(ArchitectureIds.component(file, type), file.path(),
                            type.qualifiedName(), type.kind(), type.position(), evidence.layer(), evidence.kind(),
                            evidence.detail());
                    retained.add(new AnalyzedType(file, type, component));
                    componentsById.put(component.id(), component);
                    componentsByName.put(component.qualifiedName(), component);
                    quality.inspectFields(file, type, component);
                }
            }
        }

        Set<Relationship> declared = new LinkedHashSet<>();
        for (AnalyzedType owner : retained) {
            for (Reference reference : references(owner.type())) {
                var names = TYPE_NAME.matcher(reference.type());
                while (names.find()) {
                    String targetName = resolve(owner, names.group(), nameCounts.keySet());
                    if (targetName != null && nameCounts.get(targetName) == 1) {
                        Component target = componentsByName.get(targetName);
                        if (target != null && !owner.component().id().equals(target.id())) {
                            declared.add(new Relationship(owner.component().id(), target.id(), reference.kind(),
                                    reference.member(), reference.position()));
                        }
                    }
                    if (declared.size() > MAX_RELATIONSHIPS) {
                        break;
                    }
                }
                if (declared.size() > MAX_RELATIONSHIPS) {
                    break;
                }
            }
            if (declared.size() > MAX_RELATIONSHIPS) {
                break;
            }
        }
        List<Relationship> relationships = declared.stream().limit(MAX_RELATIONSHIPS).toList();
        List<HttpEndpoint> endpoints = mappings.stream().filter(endpoint -> componentsById.containsKey(endpoint.componentId()))
                .limit(MAX_ENDPOINTS).toList();
        quality.inspectRelationships(componentsById, relationships);
        quality.inspectEndpoints(componentsById, endpoints);
        boolean truncated = mappingsTruncated || endpoints.size() < mappings.size()
                || retained.size() < discovered || declared.size() > MAX_RELATIONSHIPS || quality.truncated();
        return new ArchitectureAnalysis(new Coverage(source.summary(), discovered, truncated),
                retained.stream().map(AnalyzedType::component).toList(), endpoints, relationships, quality.findings());
    }

    private static String resolve(AnalyzedType owner, String name, Set<String> observed) {
        String scope = owner.type().qualifiedName();
        int packageLength = owner.file().packageName().length();
        while (scope.length() > packageLength) {
            String nested = scope + "." + name;
            if (observed.contains(nested)) {
                return nested;
            }
            int dot = scope.lastIndexOf('.');
            scope = dot < 0 ? "" : scope.substring(0, dot);
        }
        return JavaNames.resolve(name, owner.file(), observed);
    }

    private static List<Reference> references(JavaType type) {
        List<Reference> references = new ArrayList<>();
        type.extendsTypes().forEach(parent -> references.add(new Reference(parent, RelationKind.EXTENDS, null,
                type.position())));
        type.implementsTypes().forEach(parent -> references.add(new Reference(parent, RelationKind.IMPLEMENTS, null,
                type.position())));
        type.fields().forEach(field -> references.add(new Reference(field.type(), RelationKind.FIELD_TYPE,
                field.name(), field.position())));
        type.callables().forEach(callable -> {
            for (String parameter : callable.parameterTypes()) {
                references.add(new Reference(parameter, RelationKind.PARAMETER_TYPE, callable.name(), callable.position()));
            }
            if (callable.returnType() != null) {
                references.add(new Reference(callable.returnType(), RelationKind.RETURN_TYPE, callable.name(),
                        callable.position()));
            }
        });
        return references;
    }

    private record AnalyzedType(JavaSourceFile file, JavaType type, Component component) {
    }

    private record Reference(String type, RelationKind kind, String member, Position position) {
    }
}
