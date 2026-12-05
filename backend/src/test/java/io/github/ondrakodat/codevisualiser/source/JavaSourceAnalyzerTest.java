package io.github.ondrakodat.codevisualiser.source;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import static io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer.Status.INVALID_SOURCE;
import static io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer.Status.LIMIT_EXCEEDED;
import static io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer.Status.PARSED;
import static io.github.ondrakodat.codevisualiser.source.JavaSourceFile.ReceiverKind.FIELD;
import static io.github.ondrakodat.codevisualiser.source.JavaSourceFile.ReceiverKind.IMPLICIT;
import static io.github.ondrakodat.codevisualiser.source.JavaSourceFile.ReceiverKind.PARAMETER;
import static io.github.ondrakodat.codevisualiser.source.JavaSourceFile.ReceiverKind.TYPE_OR_FIELD;
import static io.github.ondrakodat.codevisualiser.source.JavaSourceFile.ReceiverKind.UNSUPPORTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaSourceAnalyzerTest {

    private final JavaSourceAnalyzer analyzer = new JavaSourceAnalyzer();

    @Test
    void extractsPackagesImportsInheritanceAndMembersAcrossTypeKinds() {
        JavaSourceFile file = parsed("""
                package client.api;
                import java.util.List;
                import static java.util.Collections.*;

                @interface Label { String value(); }
                interface Service extends Parent {}
                @Label("annotation-text")
                class Sample<T> extends Base<T> implements Service {
                    @Label("hidden") String first = "field-content", second;
                    Sample(List<@Label("hidden") String>[] entries) {}
                    void run(int input) {}
                    void run(String... inputs) {}
                    class Nested {}
                }
                enum State { READY, WAITING }
                record Item(String name, int count) implements Service {
                    Item { }
                }
                """);
        assertEquals("client.api", file.packageName());
        assertEquals(List.of("java.util.List", "java.util.Collections"),
                file.imports().stream().map(JavaSourceFile.ImportReference::name).toList());
        assertFalse(file.imports().getFirst().staticImport());
        assertTrue(file.imports().getLast().staticImport());
        assertTrue(file.imports().getLast().wildcard());

        var sample = type(file, "Sample");
        assertEquals(JavaSourceFile.TypeKind.CLASS, sample.kind());
        assertEquals(new JavaSourceFile.Position(7, 1), sample.position());
        assertEquals(List.of("Base<T>"), sample.extendsTypes());
        assertEquals(List.of("Service"), sample.implementsTypes());
        assertEquals(List.of("Label"), sample.annotations());
        assertEquals(List.of("first", "second"), sample.fields().stream().map(JavaSourceFile.Field::name).toList());
        assertEquals(List.of(List.of("List<String>[]"), List.of("int"), List.of("String...")),
                sample.callables().stream().map(JavaSourceFile.Callable::parameterTypes).toList());
        assertEquals(JavaSourceFile.CallableKind.CONSTRUCTOR, sample.callables().getFirst().kind());
        assertNull(sample.callables().getFirst().returnType());
        assertEquals("void", sample.callables().getLast().returnType());
        assertEquals("client.api.Sample.Nested", type(file, "Nested").qualifiedName());

        assertEquals(JavaSourceFile.TypeKind.INTERFACE, type(file, "Service").kind());
        assertEquals(List.of("Parent"), type(file, "Service").extendsTypes());
        assertEquals(JavaSourceFile.CallableKind.ANNOTATION_MEMBER,
                type(file, "Label").callables().getFirst().kind());
        assertEquals(JavaSourceFile.FieldKind.ENUM_CONSTANT, type(file, "State").fields().getFirst().kind());
        var item = type(file, "Item");
        assertEquals(JavaSourceFile.TypeKind.RECORD, item.kind());
        assertEquals(JavaSourceFile.FieldKind.RECORD_COMPONENT, item.fields().getFirst().kind());
        assertEquals(JavaSourceFile.CallableKind.COMPACT_CONSTRUCTOR, item.callables().getFirst().kind());
        assertEquals(List.of("String", "int"), item.callables().getFirst().parameterTypes());
        assertFalse(file.toString().contains("hidden"));
        assertFalse(file.toString().contains("field-content"));
    }

    @Test
    void handlesJava25SourceAndDefaultPackages() {
        JavaSourceFile file = parsed("""
                void main() {
                    int number = switch ("sample") {
                        default -> { yield 1; }
                    };
                }
                """);
        assertEquals("", file.packageName());
        assertEquals("Fixture.java", file.path());
    }

    @Test
    void doesNotReturnSpansOrDiagnosticsForUnreadableInput() {
        var syntax = analyze("class Broken { String value = \"sensitive-input\";");
        assertEquals(INVALID_SOURCE, syntax.status());
        assertNull(syntax.file());
        var encoding = analyzer.analyze("Fixture.java", new byte[] {(byte) 0xc3, 0x28});
        assertEquals(INVALID_SOURCE, encoding.status());
        assertNotNull(parsed("class Valid {}"));
    }

    @Test
    void limitsFilesAndIdentifiersBeforeExport() {
        assertEquals(LIMIT_EXCEEDED,
                analyzer.analyze("Fixture.java", new byte[JavaSourceAnalyzer.MAX_FILE_BYTES + 1]).status());
        assertEquals(LIMIT_EXCEEDED, analyze("class " + "x".repeat(257) + " {}").status());
    }

    @Test
    void extractsCallSitesWithLexicalOwnershipAndSafeReceiverHints() {
        JavaSourceFile file = parsed("""
                class Caller {
                    String field = "literal-value".trim();
                    Caller() { this.setup(start()); }
                    void invoke() {
                        this.service.submit("secret-value", 1);
                        var reference = service::save;
                        Runnable callback = () -> delayed();
                        create().finish();
                        new Runnable() { public void run() { anonymous(); } };
                        class Local { void invoke() { nested(); } }
                    }
                }
                """);
        var caller = type(file, "Caller");
        var constructor = caller.callables().getFirst();
        var invoke = caller.callables().getLast();
        var setup = call(file, "setup");
        assertEquals("this", setup.receiverHint());
        assertEquals(constructor.position(), setup.enclosingCallable());
        assertEquals(1, setup.argumentCount());

        var submit = call(file, "submit");
        assertEquals("this.service", submit.receiverHint());
        assertEquals(invoke.position(), submit.enclosingCallable());
        assertEquals(2, submit.argumentCount());
        assertEquals(5, submit.position().line());
        assertNull(call(file, "finish").receiverHint());
        assertNull(call(file, "trim").receiverHint());
        assertNull(call(file, "trim").enclosingCallable());
        assertNull(call(file, "anonymous").enclosingCallable());
        assertEquals(type(file, "Local").callables().getFirst().position(), call(file, "nested").enclosingCallable());
        assertTrue(call(file, "delayed").insideLambda());
        assertEquals(invoke.position(), call(file, "delayed").enclosingCallable());
        assertFalse(file.calls().stream().anyMatch(call -> call.name().equals("save")));
        assertFalse(file.toString().contains("secret-value"));
        assertFalse(file.toString().contains("literal-value"));
    }

    @Test
    void distinguishesReceiverFormsAndDoesNotMistakeShadowedNamesForFields() {
        JavaSourceFile file = parsed("""
                class Caller {
                    Service field;
                    private static void helper() {}
                    void invoke(Service param, Object value) {
                        helper();
                        field.fromField();
                        param.fromParameter();
                        this.field.explicitField();
                        new Service().computedReceiver();
                        if (value instanceof Service field) field.shadowedField();
                        class Nested { void invoke() { Caller.this.outerReceiver(); } }
                    }
                    void callback() {
                        java.util.function.Consumer<Service> c = field -> field.lambdaParameter();
                    }
                }
                """);
        assertEquals(IMPLICIT, call(file, "helper").receiverKind());
        assertEquals(UNSUPPORTED, call(file, "fromField").receiverKind());
        assertEquals(PARAMETER, call(file, "fromParameter").receiverKind());
        assertEquals("Service", call(file, "fromParameter").declaredReceiverType());
        assertEquals(FIELD, call(file, "explicitField").receiverKind());
        assertEquals(UNSUPPORTED, call(file, "computedReceiver").receiverKind());
        assertEquals(UNSUPPORTED, call(file, "shadowedField").receiverKind());
        assertEquals(UNSUPPORTED, call(file, "outerReceiver").receiverKind());
        assertEquals(UNSUPPORTED, call(file, "lambdaParameter").receiverKind());
        var helper = type(file, "Caller").callables().getFirst();
        assertTrue(helper.staticMethod());
        assertTrue(helper.privateOrFinalMethod());
        assertEquals(TYPE_OR_FIELD, call(parsed("class Caller { void run() { Service.run(); } }"), "run")
                .receiverKind());
    }

    @Test
    void limitsTheNumberOfExportedCallSites() {
        assertEquals(LIMIT_EXCEEDED, analyze("class Huge { void call() { " + "ping();".repeat(2_001) + " } }").status());
    }

    private JavaSourceFile parsed(String source) {
        JavaSourceAnalyzer.Result result = analyze(source);
        assertEquals(PARSED, result.status());
        return result.file();
    }

    private JavaSourceAnalyzer.Result analyze(String source) {
        return analyzer.analyze("Fixture.java", source.getBytes(StandardCharsets.UTF_8));
    }

    private static JavaSourceFile.JavaType type(JavaSourceFile file, String name) {
        return file.types().stream().filter(type -> type.name().equals(name)).findFirst().orElseThrow();
    }

    private static JavaSourceFile.CallSite call(JavaSourceFile file, String name) {
        return file.calls().stream().filter(call -> call.name().equals(name)).findFirst().orElseThrow();
    }
}
