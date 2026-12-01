# Dependency analysis

The worker reads supported Maven and Gradle declarations from the same Git commit as the other analysis results. It saves the graph with the run in PostgreSQL.

## Read a dependency graph

`GET /api/v1/projects/{projectId}/analyses/{analysisId}/dependencies` returns the fields below.

| Field | Contents |
| --- | --- |
| `coverage` | Counts of discovered, parsed, invalid and skipped manifests. `truncated` indicates that scan or graph limits omitted data. |
| `modules` | Module IDs, build tools, directories, evidence paths and any known coordinates or versions. The root directory uses an empty string. |
| `dependencies` | Edges from a module to an internal module, external coordinates or an unresolved reference. Edges retain scope or configuration, requested version, version source, and platform, type and classifier details when available. |
| `moduleLinks` | Maven aggregation and local parent inheritance plus Gradle project inclusion. |
| `cycles` | Sorted groups of mutually reachable module IDs, including self-dependencies. Cycles use retained internal dependency edges and exclude platform and structural links. |

`targetKind` is `INTERNAL`, `EXTERNAL` or `UNRESOLVED`. Maven modules match by group and artifact and by requested version when one is known. A Maven dependency with several matching in-repository modules has an unresolved target. Gradle project references are matched within their own declared build.

`versionSource` is `DECLARED`, `PROPERTY`, `MANAGED`, `CATALOG`, `MODULE` or `UNKNOWN`. A version in the graph describes a declaration or local inference. Actual artifact selection requires build-tool resolution.

A successful run with no supported manifests returns an empty graph. A pending, failed or earlier run without a stored graph returns `404 dependency_analysis_unavailable`. Older repository and Java results remain available on their existing endpoints.

## Supported declarations

- Maven reads direct dependencies, module declarations, matching in-repository parent POMs, explicit POM properties and local or inherited dependency management. Declared BOM imports appear as platform edges. Maven profiles, BOM contents and transitive artifact resolution are outside this model. [Apache Maven POM reference](https://maven.apache.org/pom.html)
- Gradle reads literal includes and project directory overrides, static dependency declarations in top-level Groovy and Kotlin dependency blocks, and the conventional `gradle/libs.versions.toml` catalog. Supported forms include coordinates, simple local version variables, project paths, map or named arguments, platform wrappers and catalog library aliases. Rich catalog versions use the first available value in strictly, require and prefer order. Generated dependencies, plugins, composite builds and custom catalogs are outside this model. [Gradle dependency declarations](https://docs.gradle.org/current/userguide/declaring_dependencies_basics.html) · [Gradle version catalogs](https://docs.gradle.org/current/userguide/version_catalogs.html)

The scan reads up to 120 manifests, 128 KiB per manifest and 4 MiB total. The graph contains up to 150 modules, 2,000 dependency edges and 500 module links. [Security boundaries](security.md)
