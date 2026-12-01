# Architecture

## Deployable components

The initial backend is a single Spring Boot application with feature packages in one Maven project. PostgreSQL stores projects, analysis history and analysis results. The Vue application is a separate client of the REST API and renders graphs with Cytoscape.js.

## Backend module responsibilities

| Module | Responsibility |
| --- | --- |
| Project management | Register repositories, manage analysis runs and expose project history through the API. |
| Repository engine | Validate remote repository URLs, acquire bounded snapshots, discover files and release temporary storage. |
| Source analysis | Detect languages and extract source elements and relationships. Java is the first analysis provider. |
| Dependency analysis | Read build declarations, resolve relationships between project modules and identify dependency cycles. |
| Architecture analysis | Classify application layers, detect architectural patterns and produce evidence for quality findings. |
| Execution flow | Build possible call chains and trace entry points. Track whether each relationship is static, inferred or runtime-confirmed. |
| Infrastructure analysis | Detect deployable components, supporting services and resource settings from configuration files. |
| Resource estimation | Estimate resource ranges by workload scenario, recording confidence, evidence, assumptions and missing information. |
| Runtime profiler | Measure an application in an isolated environment with a recorded workload and runtime environment. This module is optional and follows the MVP. |
| Report engine | Assemble summaries and exports from stored analysis results and their evidence. |

## Analysis lifecycle

1. Project management records a repository URL. Once import is available, a user can request a run identified by its own ID. Multiple runs retain independent histories for the same project.
2. The worker claims a queued run through an atomic status update. The repository engine acquires a snapshot and records its resolved commit ID.
3. Analysis modules read the bounded snapshot through the repository engine's file interface. Where providers vary by language, define an interface for their common input and output and register implementations in the source analysis package. Dependency and infrastructure analysis can also read build and deployment files.
4. Modules return structured results. Project management publishes results and the successful status in a single transaction. Record failures with a stable error code and a safe message. Release the temporary snapshot when the run finishes or fails.
5. API queries and report generation read persisted results. Clean up workspaces left behind by an interrupted worker and expire abandoned runs so the frontend can display a terminal status.

Keep controllers thin and place orchestration and transaction boundaries in application services. Analysis modules should exchange structured inputs and results. Persist those through application services and keep database entities inside backend persistence. Reads of previous results use the stored model independently of snapshot availability.

## REST API

Phase 1 exposes `GET /api/v1/projects`, `POST /api/v1/projects` and `GET /api/v1/projects/{projectId}`. Project registration stores metadata. Phase 2 will introduce submission and lookup of analysis runs under `/api/v1/projects/{projectId}/analyses` and return a run identifier for status polling. [Project REST API](api.md)

Document request and response schemas, error codes and examples as each endpoint is implemented. Use DTOs at the API boundary. Bound list sizes and add graph filters and pagination when graph reads are introduced. A graph response should allow the client to identify a node and its relationship types without downloading the repository contents.

## Persistence

The [initial data model](data-model.md) defines project and run identity, status transitions and result ownership. Add each schema migration when its corresponding feature is implemented. The [development guide](development.md) describes the local tool requirements. Review the [security boundaries](security.md) before adding repository access or runtime profiling.
