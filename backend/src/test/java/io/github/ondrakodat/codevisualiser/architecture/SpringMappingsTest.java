package io.github.ondrakodat.codevisualiser.architecture;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.github.ondrakodat.codevisualiser.architecture.HttpEndpoint.Kind;
import io.github.ondrakodat.codevisualiser.architecture.HttpEndpoint.Method;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringMappingsTest {

    @Test
    void combinesLiteralPathsAndDeclaredMethodsWithResponseBodyEvidence() {
        var result = analyze("""
                package fixture;
                import org.springframework.web.bind.annotation.*;
                import static org.springframework.web.bind.annotation.RequestMethod.HEAD;

                @RestController
                @RequestMapping(path = {"/v1", "v2/"}, method = HEAD)
                class Owners {
                    @GetMapping("/{id}") Object get() { return null; }
                    @RequestMapping(value = "submit", method = {RequestMethod.POST, RequestMethod.PATCH})
                    Object submit() { return null; }
                }
                """);
        assertEquals(10, result.endpoints().size());
        var get = result.endpoints().stream().filter(endpoint -> endpoint.handlerName().equals("get")).toList();
        assertEquals(Set.of("/v1/{id}", "/v2/{id}"), get.stream().map(HttpEndpoint::path).collect(Collectors.toSet()));
        assertEquals(Set.of(Method.GET, Method.HEAD), get.stream().map(HttpEndpoint::method).collect(Collectors.toSet()));
        assertTrue(get.stream().allMatch(endpoint -> endpoint.kind() == Kind.RESPONSE_BODY));
        assertEquals(8, get.getFirst().position().line());
        assertFalse(result.truncated());
    }

    @Test
    void keepsDynamicConditionsPrivateAndDistinguishesMvcAndResponseBodyHandlers() {
        var endpoints = analyze("""
                package fixture;
                import org.springframework.stereotype.Controller;
                import org.springframework.web.bind.annotation.*;
                import org.springframework.http.ResponseEntity;
                @Controller class View {
                    @RequestMapping String home() { return "private-view"; }
                    @GetMapping(path = {"/ok", BASE, "/{id:[0-9]+}"}, headers = "X-Private=private-value")
                    @ResponseBody Object fetch() { return null; }
                    @PostMapping("/save") ResponseEntity<String> save() { return null; }
                }
                """).endpoints();
        var home = handler(endpoints, "home").getFirst();
        assertEquals("/", home.path());
        assertEquals(Method.ANY, home.method());
        assertEquals(Kind.MVC, home.kind());
        var fetch = handler(endpoints, "fetch");
        assertEquals(2, fetch.size());
        assertEquals("/ok", fetch.getFirst().path());
        assertNull(fetch.getLast().path());
        assertTrue(fetch.stream().allMatch(endpoint -> endpoint.conditional() && endpoint.kind() == Kind.RESPONSE_BODY));
        assertEquals(Kind.RESPONSE_BODY, handler(endpoints, "save").getFirst().kind());
        assertFalse(endpoints.toString().contains("private"));
        assertFalse(endpoints.toString().contains("BASE"));
    }

    @Test
    void ignoresUnrelatedAnnotationsAndBoundsLargePathLists() {
        var foreign = analyze("""
                import org.springframework.web.bind.annotation.RestController;
                import fixture.GetMapping;
                @RestController class Wrong {
                    @GetMapping("/unrelated") void ignored() {}
                }
                """);
        assertTrue(foreign.endpoints().isEmpty());
        String paths = IntStream.range(0, 20).mapToObj(index -> "\"/route" + index + "\"")
                .collect(Collectors.joining(","));
        var bounded = analyze("""
                import org.springframework.web.bind.annotation.*;
                @RestController class Many { @GetMapping({%s}) void route() {} }
                """.formatted(paths));
        assertEquals(16, bounded.endpoints().size());
        assertTrue(bounded.truncated());
    }

    private static SpringMappings.Result analyze(String source) {
        var result = new JavaSourceAnalyzer().analyze("Fixture.java", source.getBytes(StandardCharsets.UTF_8));
        assertEquals(JavaSourceAnalyzer.Status.PARSED, result.status());
        return result.springMappings();
    }

    private static List<HttpEndpoint> handler(List<HttpEndpoint> endpoints, String name) {
        return endpoints.stream().filter(endpoint -> endpoint.handlerName().equals(name)).toList();
    }
}
