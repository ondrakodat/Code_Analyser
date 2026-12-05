# Initial data model

PostgreSQL persists repository registrations and independent analysis runs. Public identifiers are UUIDs and timestamps use `timestamptz`. Flyway applies schema changes through versioned migrations.

## Project management

| Table | Initial fields and constraints |
| --- | --- |
| `projects` | UUID primary key, normalized HTTPS repository URL with a unique constraint, and timestamps for creation and update. Keep the URL path case intact. URL eligibility and remote access policy are enforced before import. |
| `analysis_runs` | UUID primary key, project foreign key, status, requested timestamp, nullable start and finish timestamps, analyzer version, and fields for the resolved Git commit and JSONB metadata or a failure code. History is indexed by project ID, requested timestamp and run ID. |

Run states are `QUEUED`, `RUNNING`, `SUCCEEDED` and `FAILED`. The worker claims the oldest queued run with a row lock and sets `started_at`. An atomic update sets the terminal status and `finished_at` together with the resolved commit and metadata or a failure code. A worker can finish only a running run. A running job left uncompleted for two minutes is marked failed. A partial unique index allows one queued or running import per project. Queue admission uses a transaction lock to cap pending and running jobs at 20 across instances.

Detected languages and project files belong to the run that produced them. Repeating an import creates a new run. The history is sorted by request time, most recent first, with run ID as a secondary sort key. A project with no runs has no analysis status.

## Source analysis and graph

Java analysis is stored per run. `java_source_analyses` records coverage counts for discovered, parsed, invalid and skipped files. `java_source_files` stores structured details keyed by the analysis ID and repository-relative path. The source rows and the successful run state are published in one transaction. Earlier runs keep their original metadata and have no source rows.

`dependency_analyses` stores one bounded JSONB graph per analysis ID. The graph records build modules, declared dependencies, version sources, module links, cycles and manifest coverage. It is published in the same transaction as the Java results and the successful run state.

`architecture_analyses` stores one bounded JSONB model of components, endpoints, type relationships and findings per analysis ID. The transaction that publishes the run also publishes its architecture model.

`execution_flows` stores a bounded JSONB model of method declarations, local calls, HTTP entry points and unresolved site examples per analysis ID. It is published atomically with the other results and the successful run state. [Execution flow model](execution-flow.md)

| Table | Planned fields and constraints |
| --- | --- |
| `source_elements` | Run ID plus element key as the primary key, element kind, display name, qualified name and, where available, repository-relative path and source location. The key must distinguish overloaded methods and repeated names across modules. |
| `source_relationships` | Primary key comprising the run ID, source element key, target element key, relationship kind and origin (`STATIC`, `INFERRED` or `RUNTIME_CONFIRMED`). Foreign keys include the run ID for both endpoints. Index by run, endpoint and relationship kind in both directions. |

Only resolved endpoints appear as graph edges. Keep unresolved reference counts or diagnostic summaries separately, so a client can see where coverage is incomplete. Associate evidence with the run that produced it. Persist structured metadata and safe references to source locations. Temporary repository workspaces are released after analysis.

## Estimates and measurements

Later releases will store scenario, resource type, unit, value or range, confidence, evidence, assumptions and missing information for each estimate. Keep runtime measurements in their own records with their workload and environment. Both refer to the relevant analysis or profiling run and commit. This lets users compare results across versions and see the evidence behind each value.
