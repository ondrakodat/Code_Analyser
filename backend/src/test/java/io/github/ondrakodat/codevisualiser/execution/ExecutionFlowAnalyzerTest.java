package io.github.ondrakodat.codevisualiser.execution;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalyzer;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureLayer;
import io.github.ondrakodat.codevisualiser.architecture.HttpEndpoint;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.Origin;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlow.UnresolvedReason;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer;
import io.github.ondrakodat.codevisualiser.source.JavaSourceFile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExecutionFlowAnalyzerTest {

    @Test
    void connectsSpringMappingsToHandlersAndMatchesCrossFileReceivers() {
        var flow = analyze("""
                package shop.web;
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RestController;
                import shop.core.Service;
                @RestController class Controller {
                    Service service;
                    @GetMapping("/orders") Object show() { validate(); validate(); return service.find("example"); }
                    private void validate() {}
                }
                """, """
                package shop.core;
                import shop.data.OrderRepository;
                public class Service {
                    OrderRepository repo;
                    public Object find(String id) { repo.save(id); return this.repo.lookup(id); }
                }
                """, """
                package shop.data;
                import org.springframework.data.repository.CrudRepository;
                public interface OrderRepository extends CrudRepository<Object, String> {
                    Object lookup(String id);
                }
                """);

        var endpoint = flow.entryPoints().getFirst();
        assertEquals("/orders", endpoint.mapping().path());
        assertEquals(methodId(flow, "show"), endpoint.handlerId());
        assertEquals(2, edge(flow, "show", "validate").siteCount());
        assertEquals(Origin.STATIC, edge(flow, "show", "validate").origin());
        assertEquals(Origin.INFERRED, edge(flow, "show", "find").origin());
        assertEquals(Origin.INFERRED, edge(flow, "find", "lookup").origin());
        var external = flow.unresolved().getFirst();
        assertEquals("save", external.name());
        assertEquals("shop.data.OrderRepository", external.receiverType());
        assertEquals(ArchitectureLayer.REPOSITORY, external.receiverLayer());
        assertEquals(UnresolvedReason.NO_DECLARATION, external.reason());
        assertEquals(flow.coverage().observedSites(), flow.coverage().linkedSites() + flow.coverage().unresolvedSites());
        assertFalse(flow.toString().contains("example"));
    }

    @Test
    void keepsOverloadsShadowingAndDeferredCallbacksOutOfDirectCallChains() {
        var flow = analyze("""
                class Controller extends Parent {
                    Service service;
                    void run(Service parameter) {
                        this.service.work(1);
                        parameter.work(2);
                        Service service = parameter;
                        service.work(3);
                        Runnable ignored = () -> delayed();
                        create().work(4);
                        super.start();
                        ambiguous(1);
                    }
                    private void delayed() {}
                    private void ambiguous(int number) {}
                    private void ambiguous(String text) {}
                }
                """, """
                class Parent { void start() {} }
                class Service { void work(int value) {} }
                """);
        assertEquals(2, flow.calls().stream().filter(call -> call.toMethodId().equals(methodId(flow, "work"))).count());
        assertEquals(Origin.STATIC, edge(flow, "run", "start").origin());
        assertTrue(flow.unresolved().stream().anyMatch(call -> call.reason() == UnresolvedReason.DEFERRED_CALL));
        assertTrue(flow.unresolved().stream().anyMatch(call -> call.reason() == UnresolvedReason.AMBIGUOUS_OVERLOAD));
        assertEquals(2, flow.unresolved().stream().filter(call -> call.name().equals("work")).count());
        assertFalse(flow.calls().stream().anyMatch(call -> call.toMethodId().equals(methodId(flow, "delayed"))));
    }

    @Test
    void keepsDeclarationIdsSeparateForDuplicateTypesAndRefusesAnAmbiguousReceiver() {
        var flow = analyze("package model; class Service { void run() { helper(); } private void helper() {} }",
                "package model; class Service { void run() { helper(); } private void helper() {} }",
                "package model; class Test { Service service; void check() { service.run(); } }");
        var runs = flow.methods().stream().filter(method -> method.name().equals("run")).toList();
        assertNotEquals(runs.getFirst().id(), runs.getLast().id());
        assertEquals(2, flow.calls().size());
        assertEquals(UnresolvedReason.AMBIGUOUS_RECEIVER, flow.unresolved().getFirst().reason());
    }

    @Test
    void retainsEndpointHandlersBeforeApplyingTheMethodLimit() {
        String others = IntStream.range(0, ExecutionFlowAnalyzer.MAX_METHODS + 2)
                .mapToObj(index -> "void method" + index + "() {}")
                .collect(Collectors.joining("\n"));
        var flow = analyze("""
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RestController;
                @RestController class Large {
                """ + others + """
                    @GetMapping("/entry") void entry() { method1201(); }
                }
                """);
        assertEquals(ExecutionFlowAnalyzer.MAX_METHODS, flow.methods().size());
        assertEquals(methodId(flow, "entry"), flow.entryPoints().getFirst().handlerId());
        assertTrue(flow.coverage().truncated());
        assertEquals(1, flow.coverage().omittedSites());
    }

    private static ExecutionFlow analyze(String... files) {
        var analyzer = new JavaSourceAnalyzer();
        var parsed = new ArrayList<JavaSourceFile>();
        var endpoints = new ArrayList<HttpEndpoint>();
        for (String file : files) {
            var result = analyzer.analyze("Source" + parsed.size() + ".java", file.getBytes(StandardCharsets.UTF_8));
            assertEquals(JavaSourceAnalyzer.Status.PARSED, result.status());
            parsed.add(result.file());
            endpoints.addAll(result.springMappings().endpoints());
        }
        var source = new JavaSourceAnalysis(new JavaSourceAnalysis.Summary(files.length, files.length, 0, 0, true), parsed);
        return ExecutionFlowAnalyzer.analyze(source, ArchitectureAnalyzer.analyze(source, endpoints, false));
    }

    private static String methodId(ExecutionFlow flow, String name) {
        return flow.methods().stream().filter(method -> method.name().equals(name)).findFirst().orElseThrow().id();
    }

    private static ExecutionFlow.Call edge(ExecutionFlow flow, String from, String to) {
        return flow.calls().stream().filter(call -> call.fromMethodId().equals(methodId(flow, from))
                && call.toMethodId().equals(methodId(flow, to))).findFirst().orElseThrow();
    }
}
