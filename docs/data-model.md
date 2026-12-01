# Initial data model

PostgreSQL will persist repository registrations and independent analysis runs. Use UUIDs for public identifiers and `timestamptz` for timestamps. Version the schema through migrations as the relevant phases introduce persistence.

## Project management

| Table | Initial fields and constraints |
| --- | --- |
| `projects` | UUID primary key, normalized HTTPS repository URL with a unique constraint, and timestamps for creation and update. Keep the URL path case intact. URL eligibility and remote access policy are enforced before import. |
| `analysis_runs` | UUID primary key, project foreign key, status, requested timestamp, nullable start and finish timestamps, nullable resolved Git commit ID, analyzer version, and nullable failure code. Index the project ID with the requested timestamp and run ID for ordered history. |

Run states are `QUEUED`, `RUNNING`, `SUCCEEDED` and `FAILED`. A queued run can become running when a worker claims it or failed when the request cannot be executed. A running run moves to one terminal state. `started_at` is set when the worker claims the run and `finished_at` when the run becomes terminal. A successful run must have a resolved commit ID. A failed run can have a commit ID if the failure occurred after import. A repeat analysis creates a new run. Status changes and publication of results are scoped to that run.

Store detected languages, build files and module metadata against the run that produced them, beginning in Phase 2. Derive a project's latest analysis status from its most recently requested run. A project with no runs has no analysis status.

## Source analysis and graph

| Table | Planned fields and constraints |
| --- | --- |
| `source_elements` | Run ID plus element key as the primary key, element kind, display name, qualified name and, where available, repository-relative path and source location. The key must distinguish overloaded methods and repeated names across modules. |
| `source_relationships` | Primary key comprising the run ID, source element key, target element key, relationship kind and origin (`STATIC`, `INFERRED` or `RUNTIME_CONFIRMED`). Foreign keys include the run ID for both endpoints. Index by run, endpoint and relationship kind in both directions. |

Only resolved endpoints appear as graph edges. Keep unresolved reference counts or diagnostic summaries separately, so a client can see where coverage is incomplete. Associate evidence with the run that produced it. Persist structured metadata and safe references to source locations. Temporary repository workspaces are released after analysis.

## Estimates and measurements

Later releases will store scenario, resource type, unit, value or range, confidence, evidence, assumptions and missing information for each estimate. Keep runtime measurements in their own records with their workload and environment. Both refer to the relevant analysis or profiling run and commit. This lets users compare results across versions and see the evidence behind each value.
