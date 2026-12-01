# Backend

The backend uses Java 25 and Spring Boot. From this directory, run `./mvnw verify` on Linux or macOS, or `./mvnw.cmd verify` in Windows PowerShell. The Maven Wrapper installs the pinned Maven distribution, runs the test suite and builds `target/code-visualiser.jar`. The integration tests use a temporary PostgreSQL instance and require Docker. Use `./mvnw test` or `./mvnw.cmd test` to run the unit tests alone.

## Run with Docker Compose

1. Build the JAR with the Maven Wrapper as shown above.
2. Copy the root `.env.example` to `.env` and set `DB_PASSWORD` to a password for the local database.
3. From the repository root, run `docker compose up -d --wait --build`. Open `http://127.0.0.1:8080/api/v1/projects` to check the API. Set `API_PORT` in `.env` to use a different host port.
4. Stop the services with `docker compose down`. The named PostgreSQL volume retains registered projects.

## Run Spring Boot on the host

Set up `.env` as above and run `docker compose up -d --wait db` from the repository root. Set `DB_PASSWORD` in the shell that starts Spring Boot, and set `DB_USER` there if you changed the default username. For a database on a different host port, set `DB_URL` to `jdbc:postgresql://localhost:<port>/code_visualiser`. Start the backend from this directory with `./mvnw spring-boot:run` or `./mvnw.cmd spring-boot:run`.

Flyway applies versioned schema migrations at startup. Hibernate validates the schema before serving requests.

The [project REST API](../docs/api.md) documents registration, listing and lookup. The [repository import API](../docs/imports.md) covers submission, status and results. The [Java source API](../docs/java-source.md) exposes declarations and call sites. To run the optional live GitHub checks, add `-Dgit.import.live=true` to the Maven Wrapper `verify` command.

See the [backend module responsibilities](../docs/architecture.md#backend-module-responsibilities) and the [initial data model](../docs/data-model.md).
