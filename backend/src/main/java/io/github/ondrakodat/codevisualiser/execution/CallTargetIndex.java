package io.github.ondrakodat.codevisualiser.execution;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Component;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.Evidence;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.MethodNode;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.Origin;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.UnresolvedReason;
import io.github.ondrakodat.codevisualiser.source.JavaNames;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.CallSite;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Callable;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.CallableKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Field;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.JavaType;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;

final class CallTargetIndex {

    private final Map<String, List<Owner>> typesByName = new HashMap<>();
    private final Map<Location, Method> methods = new LinkedHashMap<>();
    private final Map<String, Component> components = new HashMap<>();

    CallTargetIndex(JavaSourceAnalysis source, ArchitectureAnalysis architecture) {
        Map<Location, Component> byLocation = new HashMap<>();
        for (Component component : architecture.components()) {
            components.put(component.id(), component);
            byLocation.put(new Location(component.path(), component.position()), component);
        }
        for (JavaSourceFile file : source.files()) {
            for (JavaType type : file.types()) {
                Component component = byLocation.get(new Location(file.path(), type.position()));
                ArchitectureLayer layer = component == null ? ArchitectureLayer.OTHER : component.layer();
                Owner owner = new Owner(file, type, layer, new HashMap<>(), new HashMap<>());
                typesByName.computeIfAbsent(type.qualifiedName(), ignored -> new ArrayList<>()).add(owner);
                for (Field field : type.fields()) {
                    owner.fields().putIfAbsent(field.name(), field);
                }
                for (Callable callable : type.callables()) {
                    if (callable.position() == null) {
                        continue;
                    }
                    var method = new Method(owner, callable);
                    methods.put(new Location(file.path(), callable.position()), method);
                    if (callable.kind() == CallableKind.METHOD || callable.kind() == CallableKind.ANNOTATION_MEMBER) {
                        owner.methods().computeIfAbsent(callable.name(), ignored -> new ArrayList<>()).add(method);
                    }
                }
            }
        }
    }

    List<Method> allMethods() {
        return List.copyOf(methods.values());
    }

    Method caller(String path, Position position) {
        return methods.get(new Location(path, position));
    }

    Method handler(String componentId, String name, Position position) {
        Component component = components.get(componentId);
        Method method = component == null ? null : caller(component.path(), position);
        return method != null && method.owner().type().qualifiedName().equals(component.qualifiedName())
                && method.callable().name().equals(name) ? method : null;
    }

    Resolution resolve(Method caller, CallSite site) {
        if (site.insideLambda()) {
            return Resolution.unresolved(UnresolvedReason.DEFERRED_CALL);
        }
        if (site.receiverKind() == null) {
            return Resolution.unresolved(UnresolvedReason.UNSUPPORTED_RECEIVER);
        }
        Owner owner = caller.owner();
        return switch (site.receiverKind()) {
            case IMPLICIT, THIS -> match(owner, owner, site, Evidence.LEXICAL_RECEIVER);
            case SUPER -> owner.type().extendsTypes().size() == 1
                    ? fromType(owner, owner.type().extendsTypes().getFirst(), site, Evidence.DIRECT_SUPER)
                    : Resolution.unresolved(UnresolvedReason.UNKNOWN_RECEIVER);
            case FIELD -> fromField(owner, site.receiverHint().substring("this.".length()), site);
            case PARAMETER -> fromType(owner, site.declaredReceiverType(), site, Evidence.DECLARED_PARAMETER);
            case TYPE_OR_FIELD -> owner.fields().containsKey(site.receiverHint())
                    ? fromField(owner, site.receiverHint(), site)
                    : fromType(owner, site.receiverHint(), site, Evidence.TYPE_NAME);
            case UNSUPPORTED -> Resolution.unresolved(UnresolvedReason.UNSUPPORTED_RECEIVER);
        };
    }

    private Resolution fromField(Owner owner, String name, CallSite site) {
        Field field = owner.fields().get(name);
        return field == null ? Resolution.unresolved(UnresolvedReason.UNKNOWN_RECEIVER)
                : fromType(owner, field.type(), site, Evidence.DECLARED_FIELD);
    }

    private Resolution fromType(Owner owner, String spelling, CallSite site, Evidence evidence) {
        if (spelling == null) {
            return Resolution.unresolved(UnresolvedReason.UNKNOWN_RECEIVER);
        }
        String name = JavaNames.resolveInType(eraseGenerics(spelling), owner.file(), owner.type().qualifiedName(),
                typesByName.keySet());
        List<Owner> matches = name == null ? List.of() : typesByName.getOrDefault(name, List.of());
        if (matches.size() != 1) {
            return Resolution.unresolved(matches.isEmpty() ? UnresolvedReason.UNKNOWN_RECEIVER
                    : UnresolvedReason.AMBIGUOUS_RECEIVER);
        }
        return match(owner, matches.getFirst(), site, evidence);
    }

    private static Resolution match(Owner caller, Owner receiver, CallSite site, Evidence evidence) {
        Method candidate = null;
        for (Method method : receiver.methods().getOrDefault(site.name(), List.of())) {
            if (acceptsArity(method.callable(), site.argumentCount())) {
                if (candidate != null) {
                    return new Resolution(null, receiver, null, null, UnresolvedReason.AMBIGUOUS_OVERLOAD);
                }
                candidate = method;
            }
        }
        if (candidate == null || evidence == Evidence.TYPE_NAME && !candidate.callable().staticMethod()) {
            return new Resolution(null, receiver, null, null, UnresolvedReason.NO_DECLARATION);
        }
        Callable callable = candidate.callable();
        boolean staticTarget = callable.parameterTypes().isEmpty()
                && (evidence == Evidence.LEXICAL_RECEIVER && receiver == caller
                    && (callable.staticMethod() || callable.privateOrFinalMethod())
                    || evidence == Evidence.DIRECT_SUPER);
        return new Resolution(candidate, receiver, staticTarget ? Origin.STATIC : Origin.INFERRED, evidence, null);
    }

    private static boolean acceptsArity(Callable method, int argumentCount) {
        List<String> parameters = method.parameterTypes();
        int size = parameters.size();
        return size == argumentCount || size > 0 && parameters.getLast().endsWith("...") && argumentCount >= size - 1;
    }

    private static String eraseGenerics(String type) {
        var result = new StringBuilder(type.length());
        int genericDepth = 0;
        for (int i = 0; i < type.length(); i++) {
            char character = type.charAt(i);
            if (character == '<') {
                genericDepth++;
            } else if (character == '>') {
                genericDepth--;
            } else if (genericDepth == 0) {
                result.append(character);
            }
        }
        return result.toString();
    }

    private record Location(String path, Position position) {
    }

    record Owner(JavaSourceFile file, JavaType type, ArchitectureLayer layer, Map<String, Field> fields,
                 Map<String, List<Method>> methods) {
    }

    record Method(Owner owner, Callable callable) {
        String id() {
            Position position = callable.position();
            return owner.file().path() + "#" + position.line() + ":" + position.column();
        }

        MethodNode node() {
            return new MethodNode(id(), owner.type().qualifiedName(), callable.name(), callable.kind(),
                    callable.parameterTypes(), owner.file().path(), callable.position(), owner.layer());
        }
    }

    record Resolution(Method target, Owner receiver, Origin origin, Evidence evidence, UnresolvedReason reason) {
        static Resolution unresolved(UnresolvedReason reason) {
            return new Resolution(null, null, null, null, reason);
        }
    }
}
