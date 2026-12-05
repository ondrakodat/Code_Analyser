# Code Visualiser

Code Visualiser turns a Git repository into a navigable map of its source code and dependencies. Its technical report will describe the project's architecture, relevant quality findings and infrastructure requirements with evidence and assumptions.

## Repository layout

| Path | Purpose |
| --- | --- |
| [backend/](backend/) | Java 25, Spring Boot and Maven application |
| [frontend/](frontend/) | Vue 3, TypeScript and Vite application |
| [docs/](docs/) | Development setup and technical decisions |
| [compose.yaml](compose.yaml) | Local backend and PostgreSQL services |
| [TODO.txt](TODO.txt) | Product specification and phase checklist |

Start with the [development guide](docs/development.md) for tool requirements and project conventions. See the [architecture](docs/architecture.md) and [initial data model](docs/data-model.md) for backend responsibilities and persistence. The [security boundaries](docs/security.md) define constraints for repository import and runtime profiling.

The backend registers projects, imports public Git repositories and analyzes Java source, build dependencies and Spring architecture. PostgreSQL retains import history and analysis results. See the [startup instructions](backend/README.md), [repository import API](docs/imports.md) and [architecture model](docs/architecture-analysis.md).

Use the [Vue workspace](frontend/README.md) to import repositories and open their analysis snapshots.
