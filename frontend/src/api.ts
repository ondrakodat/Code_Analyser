import type { Architecture, Dependencies, JavaFile, SourceSummary } from './analysis-model'

export interface Page<Item> {
  items: Item[]
  page: number
  size: number
  totalPages: number
  totalElements: number
}

export interface Project {
  id: string
  repositoryUrl: string
  createdAt: string
  updatedAt: string
}

export interface RepositoryMetadata {
  defaultBranch: string | null
  fileCount: number
  totalFileBytes: number
  languages: Record<string, number>
  projectFileCounts: Record<string, number>
}

export interface AnalysisRun {
  id: string
  projectId: string
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED'
  requestedAt: string
  finishedAt: string | null
  commitId: string | null
  failureCode: string | null
  metadata: RepositoryMetadata | null
}

export class ApiError extends Error {
  constructor(readonly status: number, readonly code: string | undefined, message: string) {
    super(message)
  }
}

async function request<Result>(path: string, options?: RequestInit): Promise<Result> {
  const response = await fetch(`/api/v1/projects${path}`, options)
  if (!response.ok) {
    const problem = response.headers.get('Content-Type')?.includes('application/problem+json')
      ? await response.json().catch(() => undefined)
      : undefined
    throw new ApiError(
      response.status,
      problem?.code,
      problem?.detail || `The API returned HTTP ${response.status}.`,
    )
  }
  return response.json()
}

function projectPath(projectId: string) {
  return `/${encodeURIComponent(projectId)}`
}

function runsPath(projectId: string) {
  return `${projectPath(projectId)}/analyses`
}

function runPath(projectId: string, runId: string) {
  return `${runsPath(projectId)}/${encodeURIComponent(runId)}`
}

export const api = {
  projects: (page = 0, signal?: AbortSignal) =>
    request<Page<Project>>(`?page=${page}`, { signal }),
  register: (repositoryUrl: string) => request<Project>('', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ repositoryUrl }),
  }),
  runs: (projectId: string, page = 0, signal?: AbortSignal) =>
    request<Page<AnalysisRun>>(`${runsPath(projectId)}?page=${page}`, { signal }),
  start: (projectId: string) => request<AnalysisRun>(runsPath(projectId), { method: 'POST' }),
  run: (projectId: string, runId: string, signal?: AbortSignal) =>
    request<AnalysisRun>(runPath(projectId, runId), { signal }),
  architecture: (projectId: string, runId: string, signal: AbortSignal) =>
    request<Architecture>(`${runPath(projectId, runId)}/architecture`, { signal }),
  dependencies: (projectId: string, runId: string, signal: AbortSignal) =>
    request<Dependencies>(`${runPath(projectId, runId)}/dependencies`, { signal }),
  java: (projectId: string, runId: string, page: number, signal: AbortSignal) =>
    request<Page<JavaFile> & { summary: SourceSummary }>(`${runPath(projectId, runId)}/java?page=${page}&size=50`, { signal }),
}

export function errorMessage(error: unknown) {
  return error instanceof ApiError
    ? error.message
    : 'Could not read the API response. Check that the backend is running and try again.'
}
