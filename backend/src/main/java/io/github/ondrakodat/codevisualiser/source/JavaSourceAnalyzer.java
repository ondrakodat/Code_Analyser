package io.github.ondrakodat.codevisualiser.source;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.AnnotationMemberDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.ast.nodeTypes.NodeWithExtends;
import com.github.javaparser.ast.nodeTypes.NodeWithImplements;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.WildcardType;

import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Callable;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.CallableKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Field;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.FieldKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.ImportReference;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.JavaType;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.Position;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile.TypeKind;

public final class JavaSourceAnalyzer {

    public static final int MAX_FILE_BYTES = 128 * 1024;
    private static final int MAX_AST_NODES = 30_000;
    private static final int MAX_SYMBOL_LENGTH = 256;

    private final JavaParser parser = new JavaParser(new ParserConfiguration()
            .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_25)
            .setPreprocessUnicodeEscapes(true)
            .setAttributeComments(false));

    public Result analyze(String path, byte[] input) {
        if (input.length > MAX_FILE_BYTES) {
            return new Result(Status.LIMIT_EXCEEDED, null);
        }
        try {
            String source = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(input)).toString();
            ParseResult<CompilationUnit> parsed = parser.parse(source);
            if (!parsed.isSuccessful()) {
                return new Result(Status.INVALID_SOURCE, null);
            }
            CompilationUnit unit = parsed.getResult().orElseThrow();
            if (unit.stream().limit(MAX_AST_NODES + 1L).count() > MAX_AST_NODES) {
                return new Result(Status.LIMIT_EXCEEDED, null);
            }
            return new Result(Status.PARSED, describe(path, unit));
        } catch (CharacterCodingException exception) {
            return new Result(Status.INVALID_SOURCE, null);
        } catch (SymbolTooLongException | StackOverflowError exception) {
            return new Result(Status.LIMIT_EXCEEDED, null);
        }
    }

    private static JavaSourceFile describe(String path, CompilationUnit unit) {
        String packageName = unit.getPackageDeclaration().map(declaration -> symbol(declaration.getNameAsString()))
                .orElse("");
        List<ImportReference> imports = unit.getImports().stream()
                .map(item -> new ImportReference(symbol(item.getNameAsString()), item.isStatic(), item.isAsterisk(),
                        position(item)))
                .toList();
        List<JavaType> types = new ArrayList<>();
        for (TypeDeclaration<?> declaration : unit.findAll(TypeDeclaration.class)) {
            types.add(describeType(declaration, packageName));
        }
        return new JavaSourceFile(path, packageName, imports, List.copyOf(types));
    }

    private static JavaType describeType(TypeDeclaration<?> declaration, String packageName) {
        String name = symbol(declaration.getNameAsString());
        List<String> parents = declaration instanceof NodeWithExtends<?> type
                ? type.getExtendedTypes().stream().map(JavaSourceAnalyzer::typeName).toList() : List.of();
        List<String> interfaces = declaration instanceof NodeWithImplements<?> type
                ? type.getImplementedTypes().stream().map(JavaSourceAnalyzer::typeName).toList() : List.of();
        List<Field> fields = new ArrayList<>();
        List<Callable> callables = new ArrayList<>();
        if (declaration instanceof RecordDeclaration record) {
            record.getParameters().forEach(parameter -> fields.add(new Field(FieldKind.RECORD_COMPONENT,
                    symbol(parameter.getNameAsString()), parameterType(parameter), position(parameter),
                    annotations(parameter))));
        }
        if (declaration instanceof EnumDeclaration enumType) {
            enumType.getEntries().forEach(item -> fields.add(new Field(FieldKind.ENUM_CONSTANT,
                    symbol(item.getNameAsString()), name, position(item), annotations(item))));
        }
        for (BodyDeclaration<?> member : declaration.getMembers()) {
            switch (member) {
                case FieldDeclaration field -> field.getVariables().forEach(variable -> fields.add(new Field(
                        FieldKind.FIELD, symbol(variable.getNameAsString()), typeName(variable.getType()),
                        position(variable), annotations(field))));
                case MethodDeclaration method -> callables.add(callable(CallableKind.METHOD, method.getNameAsString(),
                        method.getParameters(), typeName(method.getType()), method));
                case ConstructorDeclaration constructor -> callables.add(callable(CallableKind.CONSTRUCTOR,
                        constructor.getNameAsString(), constructor.getParameters(), null, constructor));
                case CompactConstructorDeclaration constructor when declaration instanceof RecordDeclaration record ->
                        callables.add(callable(CallableKind.COMPACT_CONSTRUCTOR, constructor.getNameAsString(),
                                record.getParameters(), null, constructor));
                case AnnotationMemberDeclaration method -> callables.add(callable(CallableKind.ANNOTATION_MEMBER,
                        method.getNameAsString(), List.of(), typeName(method.getType()), method));
                default -> { }
            }
        }
        return new JavaType(kind(declaration), name, qualifiedName(declaration, packageName), position(declaration),
                annotations(declaration), parents, interfaces, List.copyOf(fields), List.copyOf(callables));
    }

    private static Callable callable(CallableKind kind, String name, List<Parameter> parameters, String returnType,
                                     BodyDeclaration<?> node) {
        return new Callable(kind, symbol(name), parameters.stream().map(JavaSourceAnalyzer::parameterType).toList(),
                returnType, position(node), annotations(node));
    }

    private static String qualifiedName(TypeDeclaration<?> declaration, String packageName) {
        Deque<String> names = new ArrayDeque<>();
        for (Node node = declaration; node != null; node = node.getParentNode().orElse(null)) {
            if (node instanceof TypeDeclaration<?> type) {
                names.addFirst(symbol(type.getNameAsString()));
            }
        }
        if (!packageName.isEmpty()) {
            names.addFirst(packageName);
        }
        return symbol(String.join(".", names));
    }

    private static TypeKind kind(TypeDeclaration<?> declaration) {
        return switch (declaration) {
            case ClassOrInterfaceDeclaration type -> type.isInterface() ? TypeKind.INTERFACE : TypeKind.CLASS;
            case EnumDeclaration ignored -> TypeKind.ENUM;
            case RecordDeclaration ignored -> TypeKind.RECORD;
            case AnnotationDeclaration ignored -> TypeKind.ANNOTATION;
            default -> TypeKind.CLASS;
        };
    }

    private static String parameterType(Parameter parameter) {
        return symbol(typeName(parameter.getType()) + (parameter.isVarArgs() ? "..." : ""));
    }

    private static String typeName(Type type) {
        return symbol(switch (type) {
            case ArrayType array -> typeName(array.getComponentType()) + "[]";
            case ClassOrInterfaceType reference -> reference.getScope().map(scope -> typeName(scope) + ".").orElse("")
                    + reference.getNameAsString()
                    + reference.getTypeArguments().map(arguments -> "<" + String.join(",",
                            arguments.stream().map(JavaSourceAnalyzer::typeName).toList()) + ">").orElse("");
            case WildcardType wildcard -> wildcard.getExtendedType().map(bound -> "? extends " + typeName(bound))
                    .orElseGet(() -> wildcard.getSuperType().map(bound -> "? super " + typeName(bound)).orElse("?"));
            case PrimitiveType primitive -> primitive.asString();
            default -> type.isVoidType() ? "void" : "?";
        });
    }

    private static List<String> annotations(NodeWithAnnotations<?> node) {
        return node.getAnnotations().stream().map(annotation -> symbol(annotation.getNameAsString())).toList();
    }

    private static Position position(Node node) {
        return node.getBegin().map(start -> new Position(start.line, start.column)).orElse(null);
    }

    private static String symbol(String value) {
        if (value.length() > MAX_SYMBOL_LENGTH || value.codePoints()
                .anyMatch(codePoint -> Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT)) {
            throw new SymbolTooLongException();
        }
        return value;
    }

    public enum Status { PARSED, INVALID_SOURCE, LIMIT_EXCEEDED }

    public record Result(Status status, JavaSourceFile file) {
    }

    private static final class SymbolTooLongException extends RuntimeException {
    }
}
