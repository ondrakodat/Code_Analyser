# Repository import API

Register a public HTTPS repository through the [project API](api.md). Submitting an analysis starts a background import of the current default branch. The local service defaults to GitHub and accepts additional allowed hosts through the comma-separated `IMPORT_ALLOWED_HOSTS` setting.

## Submit an import

Send `POST /api/v1/projects/{projectId}/analyses` without a request body. The backend returns `202 Accepted` with the queued run and a relative `Location` header for its detail URL. An example sequence for a shell with curl is below.

```sh
curl --json '{"repositoryUrl":"https://github.com/octocat/Hello-World"}' \
  http://127.0.0.1:8080/api/v1/projects

# Substitute the id returned by the first request.
project_id='replace-with-project-id'
curl -i -X POST "http://127.0.0.1:8080/api/v1/projects/$project_id/analyses"
```

## Read status and results

Follow the `Location` header with `GET /api/v1/projects/{projectId}/analyses/{analysisId}`. Status progresses from `QUEUED` to `RUNNING` and ends at `SUCCEEDED` or `FAILED`. The detail includes the run and project IDs, timestamps, `analyzerVersion`, and the fields below.

| Field | When present | Description |
| --- | --- | --- |
| `commitId` | On success | Full Git object ID for the analyzed commit |
| `metadata` | On success | Optional default branch, regular file count, total blob bytes, language counts by extension, and counts and paths for known project files |
| `failureCode` | On failure | A stable machine-readable failure code |

Language counts are based on file extensions. File detection recognizes Maven POMs, Gradle build and settings files, npm manifests, Dockerfiles and Compose files. The list includes up to 100 safe manifest paths and sets `projectFilesTruncated` if further paths were omitted. The totals cover the whole imported snapshot.

New successful runs also have [Java source results](java-source.md), a [dependency graph](dependencies.md), an [architecture model](architecture-analysis.md) and an [execution flow model](execution-flow.md) under the same run ID.

## Read history

`GET /api/v1/projects/{projectId}/analyses?page=0&size=20` lists runs by most recent request. It returns the same pagination fields as the project API and gives the status, timestamps and commit of each run. Request an individual run to read its metadata.

## Errors and limits

| HTTP status | Code | Meaning |
| --- | --- | --- |
| 404 | `project_not_found` or `analysis_not_found` | The project or the run under that project does not exist. |
| 409 | `analysis_already_active` | The project already has a queued or running import. |
| 422 | `repository_not_allowed` | The registered URL is outside the configured import rules. |
| 429 | `analysis_queue_full` | There are 20 queued and running imports in the shared database. |

A run that fails asynchronously can report `repository_unavailable`, `destination_blocked`, `repository_not_allowed`, `import_limit_exceeded`, `import_timed_out`, `workspace_failure`, `worker_interrupted` or `import_failed`. Each service instance processes one import at a time. Set `IMPORT_WORKER_ENABLED=false` to run a backend that submits and reads runs while another instance with the same database processes them. [Security boundaries and import limits](security.md)
