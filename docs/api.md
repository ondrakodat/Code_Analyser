# Project REST API

The local backend listens at `http://127.0.0.1:8080` by default. Register and retrieve projects with this API. Use the [repository import API](imports.md) to submit and inspect analysis runs.

## Register a project

Send `POST /api/v1/projects` with `Content-Type: application/json`.

```json
{
  "repositoryUrl": "https://github.com/spring-projects/spring-boot.git"
}
```

The URL must contain an HTTPS hostname and a repository path, with either the default port or port 443. Credentials, query strings and fragments are rejected. Registration trims outer whitespace, lowercases the scheme and hostname, and removes an explicit port 443. The path retains its case. A normalized URL can be registered once.

Success returns `201 Created` with a relative `Location` header such as `/api/v1/projects/0193449e-04ff-466b-83a8-a3d6535b7de4` and a JSON body.

```json
{
  "id": "0193449e-04ff-466b-83a8-a3d6535b7de4",
  "repositoryUrl": "https://github.com/spring-projects/spring-boot.git",
  "createdAt": "2026-12-01T14:00:00Z",
  "updatedAt": "2026-12-01T14:00:00Z"
}
```

## Retrieve a project

`GET /api/v1/projects/{projectId}` returns `200 OK` with the same project fields. `projectId` is a UUID.

## List projects

`GET /api/v1/projects?page=0&size=20` returns `200 OK` with `items`, `page`, `size`, `totalElements` and `totalPages`. Each item has the same fields as the detail response. Projects are sorted by creation time descending, with UUID as a secondary sort key. The default page is `0` and the default size is `20`. Pass a nonnegative page and a size from `1` to `100`. The product of `page` and `size` must fit in a signed 32-bit integer.

## Error responses

Request errors below use `application/problem+json`. The `code` field stays stable for clients, while `detail` is a message for people.

| Status | Code | Meaning |
| --- | --- | --- |
| 400 | `invalid_repository_url` | The URL is missing or fails the registration rules. |
| 400 | `invalid_request_body` | The JSON body is missing or cannot be read. |
| 400 | `invalid_parameter` | A path or query parameter has the wrong format. |
| 400 | `invalid_pagination` | The page or size is out of bounds. |
| 404 | `project_not_found` | No project has that UUID. |
| 409 | `project_already_exists` | The normalized URL is already registered. |
