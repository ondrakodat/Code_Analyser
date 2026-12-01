package io.github.ondrakodat.codevisualiser.architecture;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.Component;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.FindingCode;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis.RelationKind;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchitectureAnalyzerTest {

    @Test
    void linksOnlyReferencedTypesAndFlagsFieldInjectionAndLayerDirection() {
        var graph = graph(
                source("src/main/java/Invoices.java", """
                        package fixture.web;
                        import java.util.List;
                        import fixture.store.InvoiceStore;
                        import fixture.store.Unused;
                        import fixture.service.InvoiceService;
                        import org.springframework.beans.factory.annotation.Autowired;
                        import org.springframework.web.bind.annotation.RestController;
                        @RestController class Invoices {
                            @Autowired List<InvoiceStore> stores;
                            Invoices(InvoiceService service) {}
                            InvoiceStore find() { return null; }
                        }
                        """),
                source("src/main/java/InvoiceService.java", """
                        package fixture.service;
                        import fixture.store.InvoiceStore;
                        @org.springframework.stereotype.Service class InvoiceService { InvoiceService(InvoiceStore store) {} }
                        """),
                source("src/main/java/InvoiceStore.java", """
                        package fixture.store;
                        @org.springframework.stereotype.Repository interface InvoiceStore {}
                        class Unused {}
                        """));
        Component controller = component(graph, "fixture.web.Invoices");
        Component repository = component(graph, "fixture.store.InvoiceStore");
        Component service = component(graph, "fixture.service.InvoiceService");
        assertTrue(graph.relationships().stream().anyMatch(edge -> edge.fromComponentId().equals(controller.id())
                && edge.toComponentId().equals(repository.id()) && edge.kind() == RelationKind.FIELD_TYPE));
        assertTrue(graph.relationships().stream().anyMatch(edge -> edge.toComponentId().equals(service.id())
                && edge.kind() == RelationKind.PARAMETER_TYPE));
        assertFalse(graph.relationships().stream().anyMatch(edge -> edge.toComponentId()
                .equals(component(graph, "fixture.store.Unused").id())));
        assertEquals(2, graph.findings().size());
        assertEquals(FindingCode.FIELD_INJECTION, graph.findings().getFirst().code());
        assertEquals("stores", graph.findings().getFirst().evidence());
        assertEquals(FindingCode.LAYER_DIRECTION, graph.findings().getLast().code());
        assertEquals(repository.id(), graph.findings().getLast().relatedComponentId());
    }

    @Test
    void flagsDuplicateMappingsWithinASourceTreeAndSkipsConditionalVariants() {
        var graph = graph(
                source("app/src/main/java/A.java", """
                        import org.springframework.web.bind.annotation.*;
                        @RestController class A { @GetMapping("/items") void one() {} }
                        """),
                source("app/src/main/java/B.java", """
                        import org.springframework.web.bind.annotation.*;
                        @RestController class B {
                            @GetMapping("/items") void same() {}
                            @GetMapping(value = "/items", params = "kind") void conditional() {}
                        }
                        """),
                source("other/src/main/java/C.java", """
                        import org.springframework.web.bind.annotation.*;
                        @RestController class C { @GetMapping("/items") void otherApp() {} }
                        """));
        assertEquals(4, graph.endpoints().size());
        assertEquals(1, graph.findings().size());
        assertEquals(FindingCode.DUPLICATE_HTTP_MAPPING, graph.findings().getFirst().code());
        assertEquals("GET /items", graph.findings().getFirst().evidence());
    }

    @Test
    void leavesAmbiguousTargetsUnlinkedAndPackageHintsOutOfLayerFindings() {
        var graph = graph(
                source("src/main/java/Client.java", """
                        package fixture.controller;
                        import fixture.store.Backend;
                        import fixture.store.Shared;
                        class Client { Backend backend; Shared shared; }
                        """),
                source("src/main/java/Backend.java", """
                        package fixture.store;
                        @org.springframework.stereotype.Repository class Backend {}
                        class Shared {}
                        """),
                source("src/test/java/Shared.java", "package fixture.store; class Shared {}"));
        assertEquals(1, graph.relationships().size());
        assertEquals(component(graph, "fixture.store.Backend").id(), graph.relationships().getFirst().toComponentId());
        assertTrue(graph.findings().isEmpty());
    }

    @Test
    void reportsWhenTheGraphReachedItsComponentLimit() {
        String types = IntStream.rangeClosed(0, ArchitectureAnalyzer.MAX_COMPONENTS)
                .mapToObj(index -> "class Type" + index + " {}").collect(Collectors.joining("\n"));
        var graph = graph(source("Fixture.java", types));
        assertEquals(ArchitectureAnalyzer.MAX_COMPONENTS + 1, graph.coverage().discoveredTypes());
        assertEquals(ArchitectureAnalyzer.MAX_COMPONENTS, graph.components().size());
        assertTrue(graph.coverage().truncated());
    }

    private static JavaSourceAnalyzer.Result source(String path, String text) {
        var result = new JavaSourceAnalyzer().analyze(path, text.getBytes(StandardCharsets.UTF_8));
        assertEquals(JavaSourceAnalyzer.Status.PARSED, result.status());
        return result;
    }

    private static ArchitectureAnalysis graph(JavaSourceAnalyzer.Result... parsed) {
        var source = new JavaSourceAnalysis(new JavaSourceAnalysis.Summary(parsed.length, parsed.length, 0, 0, true),
                Arrays.stream(parsed).map(JavaSourceAnalyzer.Result::file).toList());
        List<HttpEndpoint> endpoints = Arrays.stream(parsed)
                .flatMap(file -> file.springMappings().endpoints().stream()).toList();
        return ArchitectureAnalyzer.analyze(source, endpoints, false);
    }

    private static Component component(ArchitectureAnalysis graph, String name) {
        return graph.components().stream().filter(type -> type.qualifiedName().equals(name)).findFirst().orElseThrow();
    }
}
