# Frontend

The Vue 3 workspace registers public repositories, starts imports and displays saved analysis snapshots through the REST API.

## Run locally

1. Start the [backend and PostgreSQL](../backend/README.md).
2. From this directory run `npm ci`, then `npm run dev`.
3. Open `http://127.0.0.1:5173`. Enter a public HTTPS repository URL or use the Spring Petclinic example.

The local Vite server and preview server proxy `/api/v1` to the backend. The target uses the root `API_PORT` setting and defaults to `http://127.0.0.1:8080`. Set `CODE_VISUALISER_API_TARGET` in the shell to use a different backend origin.

Run `npm run build` to type-check the source and build the production bundle into `dist/`. Serve that bundle with `/api/v1` forwarded to the backend on the same origin.
