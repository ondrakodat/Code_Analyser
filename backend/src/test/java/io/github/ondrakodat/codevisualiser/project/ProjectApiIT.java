package io.github.ondrakodat.codevisualiser.project;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import io.github.ondrakodat.codevisualiser.CodeVisualiserApplication;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalysis;
import io.github.ondrakodat.codevisualiser.architecture.ArchitectureAnalyzer;
import io.github.ondrakodat.codevisualiser.dependency.DependencyAnalysis;
import io.github.ondrakodat.codevisualiser.execution.ExecutionFlowAnalyzer;
import io.github.ondrakodat.codevisualiser.repository.RepositoryImporter;
import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata;
import io.github.ondrakodat.codevisualiser.repository.RepositorySnapshot;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalysis;
import io.github.ondrakodat.codevisualiser.source.JavaSourceAnalyzer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectApiIT {

    private static final String PROJECTS = "/api/v1/projects";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-trixie");

    private static ConfigurableApplicationContext app;
    private static URI server;

    @BeforeAll
    static void startBackend() {
        POSTGRES.start();
        app = SpringApplication.run(CodeVisualiserApplication.class,
                "--server.address=127.0.0.1",
                "--server.port=0",
                "--code-visualiser.import.worker-enabled=false",
                "--code-visualiser.import.allowed-hosts=github.com",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword());
        server = URI.create("http://127.0.0.1:" + app.getEnvironment().getRequiredProperty("local.server.port"));
    }

    @AfterAll
    static void stopBackend() {
        try {
            if (app != null) {
                app.close();
            }
        } finally {
            POSTGRES.stop();
        }
    }

    @BeforeEach
    void clearProjects() {
        app.getBean(JdbcTemplate.class).execute("""
                TRUNCATE TABLE execution_flows, architecture_analyses, dependency_analyses, java_source_files,
                    java_source_analyses, analysis_runs, projects
                """);
    }

    @Test
    void registersAndRetrievesStoredMetadata() throws Exception {
        HttpResponse<String> created = send(registration("HTTPS://EXAMPLE.COM:443/Team/Repo.git"));
        assertEquals(201, created.statusCode());
        JsonNode project = JSON.readTree(created.body());
        String id = UUID.fromString(project.path("id").asString()).toString();
        String location = created.headers().firstValue("Location").orElseThrow();
        assertEquals(PROJECTS + "/" + id, location);
        assertEquals("https://example.com/Team/Repo.git", project.path("repositoryUrl").asString());
        assertEquals(Instant.parse(project.path("createdAt").asString()),
                Instant.parse(project.path("updatedAt").asString()));

        HttpResponse<String> found = get(location);
        assertEquals(200, found.statusCode());
        assertEquals(project, JSON.readTree(found.body()));
    }

    @Test
    void listsProjectsWithBoundsAndStableOrdering() throws Exception {
        JsonNode empty = JSON.readTree(get(PROJECTS).body());
        assertEquals(0, empty.path("items").size());
        assertEquals(20, empty.path("size").asInt());

        HttpResponse<String> older = send(registration("https://example.com/group/older"));
        HttpResponse<String> newer = send(registration("https://example.com/group/newer"));
        assertEquals(201, older.statusCode());
        assertEquals(201, newer.statusCode());

        HttpResponse<String> firstResponse = get(PROJECTS + "?page=0&size=1");
        assertEquals(200, firstResponse.statusCode());
        JsonNode first = JSON.readTree(firstResponse.body());
        assertEquals(1, first.path("items").size());
        assertEquals(JSON.readTree(newer.body()), first.path("items").path(0));
        assertEquals(2, first.path("totalElements").asInt());
        assertEquals(2, first.path("totalPages").asInt());
        JsonNode second = JSON.readTree(get(PROJECTS + "?page=1&size=1").body());
        assertEquals(JSON.readTree(older.body()), second.path("items").path(0));
    }

    @Test
    void concurrentDuplicateRegistrationsCreateOnlyOneProject() throws Exception {
        var first = CLIENT.sendAsync(registration("https://example.com/group/repo"), HttpResponse.BodyHandlers.ofString());
        var second = CLIENT.sendAsync(registration("https://EXAMPLE.COM:443/group/repo"), HttpResponse.BodyHandlers.ofString());
        var responses = Stream.of(first.get(), second.get()).toList();
        assertEquals(1, responses.stream().filter(response -> response.statusCode() == 201).count());
        HttpResponse<String> conflict = responses.stream().filter(response -> response.statusCode() == 409)
                .findFirst().orElseThrow();
        assertProblem(conflict, 409, "project_already_exists");
        assertEquals(1, JSON.readTree(get(PROJECTS).body()).path("totalElements").asInt());
    }

    @Test
    void returnsStableErrorsForInvalidInputAndMissingProjects() throws Exception {
        HttpResponse<String> invalidUrl = send(registration("https://example.com/group/repo?token=sensitive-value"));
        assertProblem(invalidUrl, 400, "invalid_repository_url");
        assertFalse(invalidUrl.body().contains("sensitive-value"));
        assertProblem(send(post("{")), 400, "invalid_request_body");
        assertProblem(get(PROJECTS + "?page=-1"), 400, "invalid_pagination");
        assertProblem(get(PROJECTS + "?size=101"), 400, "invalid_pagination");
        assertProblem(get(PROJECTS + "?page=2147483647&size=2"), 400, "invalid_pagination");
        assertProblem(get(PROJECTS + "/invalid-uuid"), 400, "invalid_parameter");
        assertProblem(get(PROJECTS + "/" + UUID.randomUUID()), 404, "project_not_found");
    }

    @Test
    void persistsMetadataAndRetainsIndependentRuns() {
        ProjectService projects = app.getBean(ProjectService.class);
        AnalysisRunStore runs = app.getBean(AnalysisRunStore.class);
        var project = projects.register("https://github.com/example/project");
        var other = projects.register("https://github.com/example/other");
        AnalysisRun queued = runs.queue(project.id());
        assertEquals(AnalysisRun.Status.QUEUED, queued.status());
        assertThrows(AnalysisRunStore.ActiveRunException.class, () -> runs.queue(project.id()));
        assertEquals(new AnalysisRunStore.ClaimedImport(queued.id(), project.repositoryUrl()),
                runs.claimNext().orElseThrow());
        assertTrue(runs.claimNext().isEmpty());

        RepositorySnapshot snapshot = snapshotFixture();
        runs.succeed(queued.id(), snapshot);
        AnalysisRun completed = runs.find(project.id(), queued.id()).orElseThrow();
        assertEquals(AnalysisRun.Status.SUCCEEDED, completed.status());
        assertEquals(snapshot.metadata(), completed.metadata());
        assertEquals(snapshot.metadata().commitId(), completed.commitId());
        assertTrue(runs.find(other.id(), queued.id()).isEmpty());
        JavaSourceStore.SourcePage source = app.getBean(JavaSourceStore.class).find(queued.id(), 0, 1)
                .orElseThrow();
        assertEquals(snapshot.javaSource().summary(), source.summary());
        assertEquals(snapshot.javaSource().files(), source.items());

        AnalysisRun later = runs.queue(project.id());
        AnalysisRunStore.AnalysisPage history = runs.list(project.id(), 0, 10);
        assertEquals(List.of(later.id(), completed.id()), history.items().stream().map(AnalysisRun::id).toList());
        assertEquals(2, history.totalElements());
        assertNull(history.items().get(1).metadata());
    }

    @Test
    void capsPendingRunsAndExpiresAnInterruptedWorker() {
        ProjectService projects = app.getBean(ProjectService.class);
        AnalysisRunStore runs = app.getBean(AnalysisRunStore.class);
        var abandoned = projects.register("https://github.com/example/abandoned");
        AnalysisRun queued = runs.queue(abandoned.id());
        runs.claimNext().orElseThrow();
        for (int i = 1; i < AnalysisRunStore.CAPACITY; i++) {
            runs.queue(projects.register("https://github.com/example/pending-" + i).id());
        }
        var overflow = projects.register("https://github.com/example/overflow");
        assertThrows(AnalysisRunStore.QueueFullException.class, () -> runs.queue(overflow.id()));

        app.getBean(JdbcTemplate.class).update(
                "UPDATE analysis_runs SET started_at = clock_timestamp() - INTERVAL '3 minutes' WHERE id = ?",
                queued.id());
        runs.expireAbandoned();
        runs.succeed(queued.id(), snapshotFixture());
        AnalysisRun expired = runs.find(abandoned.id(), queued.id()).orElseThrow();
        assertEquals(AnalysisRun.Status.FAILED, expired.status());
        assertEquals("worker_interrupted", expired.failureCode());
        assertNull(expired.metadata());
        assertTrue(app.getBean(JavaSourceStore.class).find(queued.id(), 0, 1).isEmpty());
        assertEquals(AnalysisRun.Status.QUEUED, runs.queue(overflow.id()).status());
    }

    @Test
    void rollsBackTheRunWhenOneOfItsResultsCannotBeStored() {
        ProjectService projects = app.getBean(ProjectService.class);
        AnalysisRunStore runs = app.getBean(AnalysisRunStore.class);
        JavaSourceStore javaSources = app.getBean(JavaSourceStore.class);
        var project = projects.register("https://github.com/example/rollback");
        AnalysisRun queued = runs.queue(project.id());
        runs.claimNext().orElseThrow();

        RepositorySnapshot valid = snapshotFixture();
        var duplicate = valid.javaSource().files().getFirst();
        var invalid = new RepositorySnapshot(valid.metadata(),
                new JavaSourceAnalysis(new JavaSourceAnalysis.Summary(2, 2, 0, 0, true), List.of(duplicate, duplicate)),
                valid.dependencies(), valid.architecture(), valid.executionFlow());
        assertThrows(DataIntegrityViolationException.class, () -> runs.succeed(queued.id(), invalid));
        assertEquals(AnalysisRun.Status.RUNNING, runs.find(project.id(), queued.id()).orElseThrow().status());
        assertTrue(javaSources.find(queued.id(), 0, 1).isEmpty());

        var noGraph = new RepositorySnapshot(valid.metadata(), valid.javaSource(), null, valid.architecture(),
                valid.executionFlow());
        assertThrows(DataIntegrityViolationException.class, () -> runs.succeed(queued.id(), noGraph));
        assertEquals(AnalysisRun.Status.RUNNING, runs.find(project.id(), queued.id()).orElseThrow().status());
        assertTrue(javaSources.find(queued.id(), 0, 1).isEmpty());

        var noArchitecture = new RepositorySnapshot(valid.metadata(), valid.javaSource(), valid.dependencies(), null,
                valid.executionFlow());
        assertThrows(DataIntegrityViolationException.class, () -> runs.succeed(queued.id(), noArchitecture));
        assertEquals(AnalysisRun.Status.RUNNING, runs.find(project.id(), queued.id()).orElseThrow().status());
        assertTrue(javaSources.find(queued.id(), 0, 1).isEmpty());
        assertTrue(app.getBean(DependencyStore.class).find(queued.id()).isEmpty());

        var noExecution = new RepositorySnapshot(valid.metadata(), valid.javaSource(), valid.dependencies(),
                valid.architecture(), null);
        assertThrows(DataIntegrityViolationException.class, () -> runs.succeed(queued.id(), noExecution));
        assertEquals(AnalysisRun.Status.RUNNING, runs.find(project.id(), queued.id()).orElseThrow().status());
        assertTrue(app.getBean(ArchitectureStore.class).find(queued.id()).isEmpty());

        runs.succeed(queued.id(), valid);
        assertEquals(AnalysisRun.Status.SUCCEEDED, runs.find(project.id(), queued.id()).orElseThrow().status());
        assertEquals(valid.javaSource().files(), javaSources.find(queued.id(), 0, 1).orElseThrow().items());
        assertEquals(valid.dependencies(), app.getBean(DependencyStore.class).find(queued.id()).orElseThrow());
        assertEquals(valid.architecture(), app.getBean(ArchitectureStore.class).find(queued.id()).orElseThrow());
        assertEquals(valid.executionFlow(), app.getBean(ExecutionFlowStore.class).find(queued.id()).orElseThrow());
    }

    @Test
    void submitsAndListsImportsThroughTheProjectApi() throws Exception {
        String project = registerAt("https://github.com/user/repo");
        String other = registerAt("https://example.com/user/repo");
        HttpResponse<String> queued = postTo(project + "/analyses");
        assertEquals(202, queued.statusCode());
        String location = queued.headers().firstValue("Location").orElseThrow();
        JsonNode run = JSON.readTree(queued.body());
        assertEquals(project + "/analyses/" + run.path("id").asString(), location);
        assertEquals("QUEUED", run.path("status").asString());
        assertEquals(run, JSON.readTree(get(location).body()));
        assertProblem(postTo(project + "/analyses"), 409, "analysis_already_active");
        assertProblem(postTo(other + "/analyses"), 422, "repository_not_allowed");
        assertProblem(get(other + "/analyses/" + run.path("id").asString()), 404, "analysis_not_found");

        JsonNode history = JSON.readTree(get(project + "/analyses?size=1").body());
        assertEquals(1, history.path("totalElements").asInt());
        assertEquals(run, history.path("items").path(0));
    }

    @Test
    void showsJavaCoverageAndPagesWithinTheOwningProject() throws Exception {
        String project = registerAt("https://github.com/user/java-project");
        String other = registerAt("https://github.com/user/another-project");
        HttpResponse<String> queued = postTo(project + "/analyses");
        assertEquals(202, queued.statusCode());
        String location = queued.headers().firstValue("Location").orElseThrow();
        UUID runId = UUID.fromString(JSON.readTree(queued.body()).path("id").asString());
        assertProblem(get(location + "/java"), 404, "java_source_unavailable");

        AnalysisRunStore runs = app.getBean(AnalysisRunStore.class);
        runs.claimNext().orElseThrow();
        RepositorySnapshot first = snapshotFixture();
        var differentFile = new JavaSourceAnalyzer().analyze("src/A.java",
                "package example; class A {}".getBytes(StandardCharsets.UTF_8)).file();
        runs.succeed(runId, snapshotWithFlow(first.metadata(),
                new JavaSourceAnalysis(new JavaSourceAnalysis.Summary(3, 2, 0, 1, false),
                        List.of(first.javaSource().files().getFirst(), differentFile)), first.dependencies(),
                first.architecture()));

        HttpResponse<String> initial = get(location + "/java?size=1");
        assertEquals(200, initial.statusCode());
        JsonNode page = JSON.readTree(initial.body());
        assertEquals(0, page.path("page").asInt());
        assertEquals(2, page.path("totalElements").asInt());
        assertEquals(2, page.path("totalPages").asInt());
        assertFalse(page.path("summary").path("complete").asBoolean());
        assertEquals(1, page.path("summary").path("skippedFiles").asInt());
        assertEquals("src/A.java", page.path("items").path(0).path("path").asString());
        JsonNode second = JSON.readTree(get(location + "/java?page=1&size=1").body()).path("items").path(0);
        assertEquals("src/Example.java", second.path("path").asString());
        assertEquals("print", second.path("calls").path(0).path("name").asString());
        assertProblem(get(location + "/java?size=101"), 400, "invalid_pagination");
        assertProblem(get(other + "/analyses/" + runId + "/java"), 404, "analysis_not_found");
    }

    @Test
    void keepsEarlierImportResultsAvailableWithoutJavaResults() throws Exception {
        String project = registerAt("https://github.com/user/legacy-project");
        HttpResponse<String> queued = postTo(project + "/analyses");
        String location = queued.headers().firstValue("Location").orElseThrow();
        UUID runId = UUID.fromString(JSON.readTree(queued.body()).path("id").asString());
        app.getBean(AnalysisRunStore.class).claimNext().orElseThrow();
        RepositoryMetadata metadata = snapshotFixture().metadata();
        app.getBean(JdbcTemplate.class).update("""
                UPDATE analysis_runs SET status = 'SUCCEEDED', finished_at = clock_timestamp(),
                    analyzer_version = 'repository-import/1', commit_id = ?, metadata = CAST(? AS jsonb)
                WHERE id = ?
                """, metadata.commitId(), JSON.writeValueAsString(metadata), runId);

        HttpResponse<String> existing = get(location);
        assertEquals(200, existing.statusCode());
        assertEquals(metadata.commitId(), JSON.readTree(existing.body()).path("commitId").asString());
        assertProblem(get(location + "/java"), 404, "java_source_unavailable");
        assertProblem(get(location + "/dependencies"), 404, "dependency_analysis_unavailable");
        assertProblem(get(location + "/architecture"), 404, "architecture_unavailable");
    }

    @Test
    void exposesAnAnalysisDependencyGraphWithinTheOwningProject() throws Exception {
        String project = registerAt("https://github.com/user/dependencies");
        String other = registerAt("https://github.com/user/other-dependencies");
        HttpResponse<String> queued = postTo(project + "/analyses");
        String location = queued.headers().firstValue("Location").orElseThrow();
        UUID runId = UUID.fromString(JSON.readTree(queued.body()).path("id").asString());
        assertProblem(get(location + "/dependencies"), 404, "dependency_analysis_unavailable");
        AnalysisRunStore runs = app.getBean(AnalysisRunStore.class);
        runs.claimNext().orElseThrow();
        var snapshot = snapshotFixture();
        var from = new DependencyAnalysis.Module("maven:a/pom.xml", DependencyAnalysis.BuildTool.MAVEN,
                "a", "a/pom.xml", "fixture", "a", "1.0");
        var to = new DependencyAnalysis.Module("maven:b/pom.xml", DependencyAnalysis.BuildTool.MAVEN,
                "b", "b/pom.xml", "fixture", "b", "1.0");
        var forward = new DependencyAnalysis.Dependency(from.id(), to.id(), DependencyAnalysis.TargetKind.INTERNAL,
                "fixture", "b", "1.0", DependencyAnalysis.VersionSource.DECLARED, "compile", null, false, "jar", null);
        var backward = new DependencyAnalysis.Dependency(to.id(), from.id(), DependencyAnalysis.TargetKind.INTERNAL,
                "fixture", "a", "1.0", DependencyAnalysis.VersionSource.DECLARED, "compile", null, false, "jar", null);
        var graph = new DependencyAnalysis(new DependencyAnalysis.Coverage(2, 2, 0, 0, false),
                List.of(from, to), List.of(forward, backward), List.of(), List.of(List.of(from.id(), to.id())));
        runs.succeed(runId, snapshotWithFlow(snapshot.metadata(), snapshot.javaSource(), graph,
                snapshot.architecture()));

        HttpResponse<String> response = get(location + "/dependencies");
        assertEquals(200, response.statusCode());
        assertEquals(JSON.valueToTree(graph), JSON.readTree(response.body()));
        assertProblem(get(other + "/analyses/" + runId + "/dependencies"), 404, "analysis_not_found");
    }

    @Test
    void exposesTheArchitectureModelWithinTheOwningProject() throws Exception {
        String project = registerAt("https://github.com/user/architecture");
        String other = registerAt("https://github.com/user/other-architecture");
        HttpResponse<String> queued = postTo(project + "/analyses");
        assertEquals(202, queued.statusCode());
        String location = queued.headers().firstValue("Location").orElseThrow();
        UUID runId = UUID.fromString(JSON.readTree(queued.body()).path("id").asString());
        assertProblem(get(location + "/architecture"), 404, "architecture_unavailable");
        AnalysisRunStore runs = app.getBean(AnalysisRunStore.class);
        runs.claimNext().orElseThrow();

        var parsed = new JavaSourceAnalyzer().analyze("src/main/java/Orders.java", """
                package fixture;
                import org.springframework.beans.factory.annotation.Autowired;
                import org.springframework.web.bind.annotation.*;
                @RestController class Orders {
                    @Autowired Object dependency;
                    @PostMapping("/orders") void add() {}
                }
                """.getBytes(StandardCharsets.UTF_8));
        var source = new JavaSourceAnalysis(new JavaSourceAnalysis.Summary(1, 1, 0, 0, true), List.of(parsed.file()));
        var architecture = ArchitectureAnalyzer.analyze(source, parsed.springMappings().endpoints(), false);
        var fixture = snapshotFixture();
        runs.succeed(runId, snapshotWithFlow(fixture.metadata(), source, fixture.dependencies(), architecture));

        HttpResponse<String> response = get(location + "/architecture");
        assertEquals(200, response.statusCode());
        JsonNode result = JSON.readTree(response.body());
        assertEquals(JSON.valueToTree(architecture), result);
        assertEquals("/orders", result.path("endpoints").path(0).path("path").asString());
        assertEquals("FIELD_INJECTION", result.path("findings").path(0).path("code").asString());
        assertProblem(get(other + "/analyses/" + runId + "/architecture"), 404, "analysis_not_found");
    }

    @Test
    void publishesExecutionOnlyForTheOwningRunAndHandlesLegacySnapshots() throws Exception {
        String project = registerAt("https://github.com/user/execution");
        String other = registerAt("https://github.com/user/other-execution");
        String location = postTo(project + "/analyses").headers().firstValue("Location").orElseThrow();
        UUID runId = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
        assertProblem(get(location + "/execution"), 404, "execution_flow_unavailable");

        var runs = app.getBean(AnalysisRunStore.class);
        runs.claimNext().orElseThrow();
        var fixture = snapshotFixture();
        runs.succeed(runId, fixture);
        var response = get(location + "/execution");
        assertEquals(200, response.statusCode());
        assertEquals(JSON.valueToTree(fixture.executionFlow()), JSON.readTree(response.body()));
        assertProblem(get(other + "/analyses/" + runId + "/execution"), 404, "analysis_not_found");

        app.getBean(JdbcTemplate.class).update("DELETE FROM execution_flows WHERE analysis_id = ?", runId);
        assertProblem(get(location + "/execution"), 404, "execution_flow_unavailable");
        assertEquals(200, get(location + "/java").statusCode());
        assertEquals(200, get(location + "/architecture").statusCode());
    }

    @Test
    @EnabledIfSystemProperty(named = "git.import.live", matches = "true")
    void publishesMetadataAndJavaResultsFromAPublicRepositoryToTheApi() throws Exception {
        String project = registerAt("https://github.com/spring-projects/spring-petclinic");
        HttpResponse<String> queued = postTo(project + "/analyses");
        assertEquals(202, queued.statusCode());
        String location = queued.headers().firstValue("Location").orElseThrow();
        new ProjectImportWorker(app.getBean(AnalysisRunStore.class), app.getBean(RepositoryImporter.class)).processNext();
        HttpResponse<String> response = get(location);
        assertEquals(200, response.statusCode());
        JsonNode result = JSON.readTree(response.body());
        assertEquals("SUCCEEDED", result.path("status").asString(), response.body());
        assertTrue(result.path("commitId").asString().matches("[a-f0-9]{40}"));
        assertEquals(result.path("commitId"), result.path("metadata").path("commitId"));
        assertTrue(result.path("metadata").path("fileCount").asInt() > 0);

        HttpResponse<String> source = get(location + "/java");
        assertEquals(200, source.statusCode());
        JsonNode page = JSON.readTree(source.body());
        assertTrue(page.path("summary").path("parsedFiles").asInt() > 0);
        assertEquals(result.path("metadata").path("languages").path("JAVA").asInt(),
                page.path("summary").path("discoveredFiles").asInt());
        assertTrue(page.path("items").values().stream().anyMatch(file -> file.path("calls").size() > 0));
        HttpResponse<String> dependencyResponse = get(location + "/dependencies");
        assertEquals(200, dependencyResponse.statusCode());
        JsonNode graph = JSON.readTree(dependencyResponse.body());
        assertTrue(graph.path("modules").values().stream().anyMatch(module -> module.path("tool").asString().equals("MAVEN")));
        assertTrue(graph.path("dependencies").values().stream().anyMatch(edge ->
                edge.path("group").asString("").equals("org.springframework.boot")));
        HttpResponse<String> architectureResponse = get(location + "/architecture");
        assertEquals(200, architectureResponse.statusCode());
        JsonNode architecture = JSON.readTree(architectureResponse.body());
        List<String> layers = architecture.path("components").values().stream()
                .map(component -> component.path("layer").asString()).toList();
        assertTrue(layers.containsAll(List.of("CONTROLLER", "REPOSITORY", "ENTITY", "CONFIGURATION")));
        assertTrue(architecture.path("endpoints").values().stream().anyMatch(endpoint ->
                endpoint.path("method").asString().equals("GET") && !endpoint.path("path").isNull()));
        var executionResponse = get(location + "/execution");
        assertEquals(200, executionResponse.statusCode());
        JsonNode execution = JSON.readTree(executionResponse.body());
        assertTrue(execution.path("coverage").path("linkedSites").asInt() > 0);
        assertTrue(execution.path("entryPoints").values().stream().anyMatch(entry ->
                entry.path("mapping").path("method").asString().equals("GET") && entry.path("handlerId").isString()));
    }

    private static String registerAt(String url) throws IOException, InterruptedException {
        HttpResponse<String> response = send(registration(url));
        assertEquals(201, response.statusCode());
        return response.headers().firstValue("Location").orElseThrow();
    }

    private static HttpResponse<String> postTo(String path) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(server.resolve(path)).timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.noBody()).build());
    }

    private static RepositorySnapshot snapshotFixture() {
        var metadata = new RepositoryMetadata("0123456789012345678901234567890123456789", "main", 2, 32,
                Map.of(RepositoryMetadata.Language.JAVA, 1),
                Map.of(RepositoryMetadata.ProjectFileKind.MAVEN, 1),
                List.of(new RepositoryMetadata.ProjectFile(RepositoryMetadata.ProjectFileKind.MAVEN, "pom.xml")),
                false);
        var source = new JavaSourceAnalyzer().analyze("src/Example.java",
                "package example; class Example { void greet() { print(); } }".getBytes(StandardCharsets.UTF_8));
        var javaSource = new JavaSourceAnalysis(new JavaSourceAnalysis.Summary(1, 1, 0, 0, true),
                List.of(source.file()));
        var dependencies = new DependencyAnalysis(new DependencyAnalysis.Coverage(0, 0, 0, 0, false),
                List.of(), List.of(), List.of(), List.of());
        return snapshotWithFlow(metadata, javaSource, dependencies,
                ArchitectureAnalyzer.analyze(javaSource, source.springMappings().endpoints(), false));
    }

    private static RepositorySnapshot snapshotWithFlow(RepositoryMetadata metadata, JavaSourceAnalysis source,
                                                       DependencyAnalysis dependencies, ArchitectureAnalysis architecture) {
        return new RepositorySnapshot(metadata, source, dependencies, architecture,
                ExecutionFlowAnalyzer.analyze(source, architecture));
    }

    private static HttpRequest registration(String url) {
        return post(JSON.createObjectNode().put("repositoryUrl", url).toString());
    }

    private static HttpRequest post(String json) {
        return HttpRequest.newBuilder(server.resolve(PROJECTS))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
    }

    private static HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(server.resolve(path)).timeout(Duration.ofSeconds(10)).GET().build());
    }

    private static HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"));
        assertEquals(code, JSON.readTree(response.body()).path("code").asString());
    }
}
