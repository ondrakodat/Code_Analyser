# Development guide

## Environment check

Checked on 2026-12-01 in the Windows PowerShell workspace. Run the same commands in your own shell to verify your installation.

| Tool | Check | Result |
| --- | --- | --- |
| PowerShell | `$PSVersionTable.PSVersion` | 7.6.9 |
| Git | `git --version` | 2.56.0.windows.2 |
| Java 25 JDK | `java -version` and `javac -version` | Eclipse Temurin 25.0.5 |
| Maven | `mvn --version` | `mvn` unavailable on `PATH`. Use the checked-in wrapper in `backend/`. |
| Node.js and npm | `node --version` and `npm --version` | Node.js 24.22.3 and npm 11.19.1 |
| Docker and Compose | `docker --version` and `docker compose version` | Docker 29.9.3 and Compose 5.7.1 |
| Docker engine | `docker info --format '{{.ServerVersion}}'` | Docker Desktop Linux engine 29.9.3. Access was verified outside the restricted sandbox. |
| PostgreSQL client | `psql --version` | `psql` unavailable on `PATH`. The planned development database runs via Compose. |

Backend development requires Java 25. The Maven Wrapper exposes the same build entry point on Windows and Unix. Use a Docker engine accessible to the development shell for Compose and Testcontainers. Node.js and npm are required when frontend development begins. [Backend build instructions](../backend/README.md)

If Maven Central uses a TLS certificate chain trusted by Windows and Maven reports a PKIX error, add `-Djavax.net.ssl.trustStoreType=Windows-ROOT -Djavax.net.ssl.trustStore=NONE` to `MAVEN_OPTS` for the build shell. Maven then uses the Windows root certificate store for TLS verification.

## Conventions

- Organize backend code by feature and keep test packages aligned with the packages they cover. Use JUnit for unit tests and Testcontainers for persistence integration tests when those features are introduced.
- Use explicit TypeScript types at the API boundary and keep Vue components focused on the user interface. Keep backend persistence models out of API contracts.
- Store source as UTF-8. Use four spaces for Java and two for XML, YAML, TypeScript and Vue. Follow `.editorconfig` for line endings and whitespace.
- Use versioned database migrations and keep local credentials in ignored environment files. Commit example configuration with placeholders when it becomes relevant.
- Check the current phase in `TODO.txt` before starting work. Keep each commit focused on one change that can be reviewed and verified independently.
