# Backend

The backend uses Java 25 and Spring Boot. From this directory, build its executable JAR with `./mvnw verify` on Linux or macOS, or `./mvnw.cmd verify` in Windows PowerShell. The checked-in Maven Wrapper installs the pinned Maven distribution for the build.

## Run locally

Copy the root `.env.example` to `.env`, choose a local `DB_PASSWORD` and run `docker compose up -d --wait db` from the repository root. Start the backend from this directory with `./mvnw spring-boot:run` or `./mvnw.cmd spring-boot:run`. Set `DB_PASSWORD` in the shell that starts Spring Boot. Compose reads `.env` for its own variables. Set `DB_USER` in the shell if you changed the default username. For a database on a different port, set `DB_URL` to `jdbc:postgresql://localhost:<port>/code_visualiser`.

Flyway applies versioned schema migrations at startup. Hibernate validates the schema before serving requests.

The [project REST API](../docs/api.md) documents registration, listing and lookup.

See the [backend module responsibilities](../docs/architecture.md#backend-module-responsibilities) and the [initial data model](../docs/data-model.md).
