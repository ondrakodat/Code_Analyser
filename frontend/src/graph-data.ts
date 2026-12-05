import { onBeforeUnmount, shallowRef } from 'vue'
import { api, errorMessage } from './api'
import type { Architecture, Dependencies, JavaFile } from './analysis-model'

function resource<T>(fetch: () => Promise<T>, signal: AbortSignal) {
  const data = shallowRef<T>()
  const loading = shallowRef(false)
  const error = shallowRef('')

  async function load() {
    if (data.value !== undefined || loading.value || signal.aborted) return
    loading.value = true
    error.value = ''
    try {
      const result = await fetch()
      if (!signal.aborted) data.value = result
    } catch (reason) {
      if (!signal.aborted) error.value = errorMessage(reason)
    } finally {
      loading.value = false
    }
  }

  return { data, loading, error, load }
}

export function useSnapshotGraphs(projectId: string, runId: string) {
  const controller = new AbortController()
  const { signal } = controller
  onBeforeUnmount(() => controller.abort())

  async function readSource() {
    const files = new Map<string, JavaFile>()
    for (let page = 0; ; page++) {
      const result = await api.java(projectId, runId, page, signal)
      for (const file of result.items) files.set(file.path, file)
      if (page + 1 >= result.totalPages) return files
    }
  }

  const architecture = resource<Architecture>(() => api.architecture(projectId, runId, signal), signal)
  const dependencies = resource<Dependencies>(() => api.dependencies(projectId, runId, signal), signal)
  const source = resource<ReadonlyMap<string, JavaFile>>(readSource, signal)
  return { architecture, dependencies, source }
}
