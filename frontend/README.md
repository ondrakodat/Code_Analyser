# Frontend

The Vue 3 workspace registers public repositories, starts imports and displays saved analysis snapshots through the REST API.

## Run locally

1. Start the [backend and PostgreSQL](../backend/README.md).
2. From this directory run `npm ci`, then `npm run dev`.
3. Open `http://127.0.0.1:5173`. Enter a public HTTPS repository URL or use the Spring Petclinic example.

The local Vite server and preview server proxy `/api/v1` to the backend. The target uses the root `API_PORT` setting and defaults to `http://127.0.0.1:8080`. Set `CODE_VISUALISER_API_TARGET` in the shell to use a different backend origin.

Run `npm run build` to type-check the source and build the production bundle into `dist/`. Serve that bundle with `/api/v1` forwarded to the backend on the same origin.

## Explore a snapshot

- **Classes** shows Java types and local inheritance, implementation, field, parameter and return-type relationships. The inspector includes source positions, methods, constructors, fields and available Spring mappings and architecture findings.
- **Packages** uses declared Java packages and combines type relationships across package boundaries. Expand a package and select a type to inspect it in the class graph.
- **Modules** shows internal Maven and Gradle dependencies and structural build links. Select a module to inspect its manifest and declared dependencies, including external dependencies.

Search by element name or qualified name. The class view also searches method and constructor names and returns their declaring types. Filter using the available layers, build tools and relationship kinds. Choose a node on the canvas or use the keyboard-accessible element picker. The inspector lists connected nodes and can calculate a shortest directed path using the current filters. Use the cycle selector when the current model includes cycles. Module cycle detection uses internal dependencies and excludes platform and structural links.

The explorer loads graph data for the current snapshot on demand. Java declarations are requested in pages when opening the package graph, inspecting a class or searching by method name. Related edges are combined by direction and kind. The canvas draws at most 100 elements and 420 connections at once. Results are paged in groups of 80, and search, selection and paths bring relevant elements into view. The graph footer shows the drawn and available counts. The inspector displays the full path even if the canvas reaches its draw limit.

The graphs reflect the available static models and their coverage limits. A snapshot saved before a particular analyzer was added can be missing that graph. A new analysis of the current default branch can generate those results. [Architecture model](../docs/architecture-analysis.md) · [Dependency model](../docs/dependencies.md)

Run `npm test` to verify graph mapping, directed paths, cycle detection and large graph windows.
