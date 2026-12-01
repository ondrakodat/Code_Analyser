package io.github.ondrakodat.codevisualiser.project;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import io.github.ondrakodat.codevisualiser.CodeVisualiserApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        app.getBean(JdbcTemplate.class).execute("TRUNCATE TABLE projects");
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
