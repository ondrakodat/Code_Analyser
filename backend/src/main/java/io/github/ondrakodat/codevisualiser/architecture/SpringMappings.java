package io.github.ondrakodat.codevisualiser.architecture;

import io.github.ondrakodat.codevisualiser.source.JavaNames;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.EvidenceKind;
import io.github.ondrakodat.codevisualiser.architecture.HttpEndpoint.Kind;
import io.github.ondrakodat.codevisualiser.architecture.HttpEndpoint.Method;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.JavaType;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;

import static io.github.ondrakodat.codevisualiser.architecture.LayerClassifier.REST_CONTROLLER;
import static io.github.ondrakodat.codevisualiser.architecture.LayerClassifier.WEB;

public final class SpringMappings {

    private static final String REQUEST_MAPPING = WEB + "RequestMapping";
    private static final String REQUEST_METHOD = WEB + "RequestMethod";
    private static final String RESPONSE_BODY = WEB + "ResponseBody";
    private static final String RESPONSE_ENTITY = "org.springframework.http.ResponseEntity";
    private static final Map<String, Method> SHORTCUTS = Map.of(
            WEB + "GetMapping", Method.GET, WEB + "PostMapping", Method.POST, WEB + "PutMapping", Method.PUT,
            WEB + "PatchMapping", Method.PATCH, WEB + "DeleteMapping", Method.DELETE);
    private static final Set<String> MAPPINGS = Set.of(REQUEST_MAPPING, WEB + "GetMapping", WEB + "PostMapping",
            WEB + "PutMapping", WEB + "PatchMapping", WEB + "DeleteMapping");
    private static final Set<String> CONDITIONS = Set.of("params", "headers", "consumes", "produces", "version");
    private static final Pattern PATH = Pattern.compile("(?:[A-Za-z0-9._~/*?-]|\\{\\*?[A-Za-z_][A-Za-z0-9_]*})*");
    private static final int MAX_PATHS = 16;
    private static final int MAX_FILE_ENDPOINTS = 200;
    private static final RoutePath ROOT = new RoutePath("");
    private static final RoutePath UNRESOLVED = new RoutePath(null);
    private static final Mapping DEFAULT = new Mapping(List.of(ROOT), Set.of(), false, false);

    private SpringMappings() {
    }

    public static Result extract(JavaSourceFile file, CompilationUnit unit) {
        Map<Position, JavaType> types = new HashMap<>();
        file.types().forEach(type -> types.put(type.position(), type));
        Set<HttpEndpoint> endpoints = new LinkedHashSet<>();
        boolean truncated = false;
        for (TypeDeclaration<?> declaration : unit.findAll(TypeDeclaration.class)) {
            JavaType type = types.get(position(declaration));
            if (type == null) {
                continue;
            }
            LayerClassifier.Evidence layer = LayerClassifier.classify(file, type);
            if (layer.layer() != ArchitectureLayer.CONTROLLER
                    || layer.kind() != EvidenceKind.SPRING_OR_JPA_ANNOTATION) {
                continue;
            }
            Mapping primary = mapping(file, declaration);
            Mapping base = primary == null ? DEFAULT : primary;
            boolean bodyType = hasAnnotation(file, declaration, REST_CONTROLLER)
                    || hasAnnotation(file, declaration, RESPONSE_BODY);
            for (MethodDeclaration method : declaration.getMethods()) {
                Mapping handler = mapping(file, method);
                if (handler == null) {
                    continue;
                }
                boolean responseBody = bodyType || hasAnnotation(file, method, RESPONSE_BODY)
                        || isResponseEntity(file, method);
                Kind kind = responseBody ? Kind.RESPONSE_BODY : Kind.MVC;
                truncated |= base.truncated() || handler.truncated();
                Set<Method> methods = combineMethods(base, handler);
                String component = ArchitectureIds.component(file, type);
                for (RoutePath prefix : base.paths()) {
                    for (RoutePath suffix : handler.paths()) {
                        for (Method verb : methods) {
                            endpoints.add(new HttpEndpoint(component, method.getNameAsString(), position(method), verb,
                                    combinePath(prefix, suffix), kind, base.conditional() || handler.conditional()));
                            if (endpoints.size() > MAX_FILE_ENDPOINTS) {
                                return new Result(endpoints.stream().limit(MAX_FILE_ENDPOINTS).toList(), true);
                            }
                        }
                    }
                }
            }
        }
        return new Result(List.copyOf(endpoints), truncated);
    }

    private static Mapping mapping(JavaSourceFile file, NodeWithAnnotations<?> target) {
        for (AnnotationExpr annotation : target.getAnnotations()) {
            String name = JavaNames.resolve(annotation.getNameAsString(), file, MAPPINGS);
            if (name != null) {
                return describe(file, name, annotation);
            }
        }
        return null;
    }

    private static Mapping describe(JavaSourceFile file, String name, AnnotationExpr annotation) {
        Map<String, Expression> attributes = new HashMap<>();
        if (annotation instanceof NormalAnnotationExpr normal) {
            normal.getPairs().forEach(pair -> attributes.put(pair.getNameAsString(), pair.getValue()));
        } else if (annotation instanceof SingleMemberAnnotationExpr shorthand) {
            attributes.put("value", shorthand.getMemberValue());
        }
        Expression path = attributes.get("path");
        Expression value = attributes.get("value");
        List<Expression> values = expressions(path != null ? path : value);
        List<RoutePath> paths = new ArrayList<>();
        if (path != null && value != null && !path.equals(value)) {
            paths.add(UNRESOLVED);
        } else if (values.isEmpty()) {
            paths.add(ROOT);
        } else {
            values.stream().limit(MAX_PATHS).map(SpringMappings::routePath).distinct().forEach(paths::add);
        }
        Set<Method> methods = EnumSet.noneOf(Method.class);
        if (name.equals(REQUEST_MAPPING)) {
            expressions(attributes.get("method")).forEach(expression -> methods.add(requestMethod(file, expression)));
        } else {
            methods.add(SHORTCUTS.get(name));
        }
        boolean conditional = attributes.keySet().stream().anyMatch(CONDITIONS::contains);
        return new Mapping(paths, methods, conditional, values.size() > MAX_PATHS);
    }

    private static List<Expression> expressions(Expression expression) {
        if (expression instanceof ArrayInitializerExpr array) {
            return array.getValues();
        }
        return expression == null ? List.of() : List.of(expression);
    }

    private static RoutePath routePath(Expression expression) {
        if (expression instanceof StringLiteralExpr literal) {
            String path = literal.asString();
            if (path.length() <= 256 && PATH.matcher(path).matches()) {
                return new RoutePath(path);
            }
        }
        return UNRESOLVED;
    }

    private static Method requestMethod(JavaSourceFile file, Expression expression) {
        String enumValue;
        if (expression instanceof FieldAccessExpr field) {
            String owner = qualifiedExpression(field.getScope());
            if (owner == null || JavaNames.resolve(owner, file, Set.of(REQUEST_METHOD)) == null) {
                return Method.UNKNOWN;
            }
            enumValue = field.getNameAsString();
        } else if (expression instanceof NameExpr name && file.imports().stream().anyMatch(item -> item.staticImport()
                && (item.wildcard() ? item.name().equals(REQUEST_METHOD)
                : item.name().equals(REQUEST_METHOD + "." + name.getNameAsString())))) {
            enumValue = name.getNameAsString();
        } else {
            return Method.UNKNOWN;
        }
        return switch (enumValue) {
            case "GET" -> Method.GET;
            case "HEAD" -> Method.HEAD;
            case "POST" -> Method.POST;
            case "PUT" -> Method.PUT;
            case "PATCH" -> Method.PATCH;
            case "DELETE" -> Method.DELETE;
            case "OPTIONS" -> Method.OPTIONS;
            case "TRACE" -> Method.TRACE;
            default -> Method.UNKNOWN;
        };
    }

    private static String qualifiedExpression(Expression expression) {
        if (expression instanceof NameExpr name) {
            return name.getNameAsString();
        }
        if (expression instanceof FieldAccessExpr field) {
            String parent = qualifiedExpression(field.getScope());
            return parent == null ? null : parent + "." + field.getNameAsString();
        }
        return null;
    }

    private static Set<Method> combineMethods(Mapping base, Mapping handler) {
        Set<Method> merged = EnumSet.noneOf(Method.class);
        merged.addAll(base.methods());
        merged.addAll(handler.methods());
        return merged.isEmpty() ? EnumSet.of(Method.ANY) : merged;
    }

    private static String combinePath(RoutePath prefix, RoutePath suffix) {
        if (prefix.value() == null || suffix.value() == null) {
            return null;
        }
        String base = withLeadingSlash(prefix.value());
        String tail = withLeadingSlash(suffix.value());
        if (base.isEmpty() && tail.isEmpty()) {
            return "/";
        }
        return base.endsWith("/") && tail.startsWith("/") ? base + tail.substring(1) : base + tail;
    }

    private static String withLeadingSlash(String path) {
        return path.isEmpty() || path.startsWith("/") ? path : "/" + path;
    }

    private static boolean hasAnnotation(JavaSourceFile file, NodeWithAnnotations<?> node, String annotation) {
        return node.getAnnotations().stream()
                .anyMatch(item -> JavaNames.resolve(item.getNameAsString(), file, Set.of(annotation)) != null);
    }

    private static boolean isResponseEntity(JavaSourceFile file, MethodDeclaration method) {
        return method.getType().isClassOrInterfaceType() && JavaNames.resolve(
                method.getType().asClassOrInterfaceType().getNameWithScope(), file, Set.of(RESPONSE_ENTITY)) != null;
    }

    private static Position position(Node node) {
        return node.getBegin().map(start -> new Position(start.line, start.column)).orElse(null);
    }

    public record Result(List<HttpEndpoint> endpoints, boolean truncated) {
    }

    private record RoutePath(String value) {
    }

    private record Mapping(List<RoutePath> paths, Set<Method> methods, boolean conditional, boolean truncated) {
    }
}
