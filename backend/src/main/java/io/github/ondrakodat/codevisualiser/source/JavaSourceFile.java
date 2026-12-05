package io.github.ondrakodat.codevisualiser.source;

import java.util.List;

public record JavaSourceFile(String path, String packageName, List<ImportReference> imports,
                             List<JavaType> types, List<CallSite> calls) {

    public record Position(int line, int column) {
    }

    public record ImportReference(String name, boolean staticImport, boolean wildcard, Position position) {
    }

    public record JavaType(TypeKind kind, String name, String qualifiedName, Position position,
                           List<String> annotations, List<String> extendsTypes, List<String> implementsTypes,
                           List<Field> fields, List<Callable> callables) {
    }

    public record Field(FieldKind kind, String name, String type, Position position, List<String> annotations) {
    }

    public record Callable(CallableKind kind, String name, List<String> parameterTypes, String returnType,
                           Position position, List<String> annotations, boolean staticMethod,
                           boolean privateOrFinalMethod) {
    }

    public record CallSite(String name, int argumentCount, String receiverHint, Position position,
                           Position enclosingCallable, boolean insideLambda, ReceiverKind receiverKind,
                           String declaredReceiverType) {
    }

    public enum TypeKind { CLASS, INTERFACE, ENUM, RECORD, ANNOTATION }

    public enum FieldKind { FIELD, RECORD_COMPONENT, ENUM_CONSTANT }

    public enum CallableKind { METHOD, CONSTRUCTOR, COMPACT_CONSTRUCTOR, ANNOTATION_MEMBER }

    public enum ReceiverKind { IMPLICIT, THIS, SUPER, FIELD, TYPE_OR_FIELD, PARAMETER, UNSUPPORTED }
}
