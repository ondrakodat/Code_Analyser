import { computed, onMounted, ref, watch } from 'vue'
import { ApiError, api, errorMessage } from './api'
import type { AnalysisRun, Project } from './api'

export const isActive = (run: AnalysisRun | null) =>
  run?.status === 'QUEUED' || run?.status === 'RUNNING'

export function useWorkspace() {
  const projects = ref<Project[]>([])
  const project = ref<Project | null>(null)
  const runs = ref<AnalysisRun[]>([])
  const run = ref<AnalysisRun | null>(null)
  const nextProjectPage = ref<number | null>(0)
  const nextRunPage = ref<number | null>(null)
  const loadingProjects = ref(false)
  const loadingRuns = ref(false)
  const registering = ref(false)
  const starting = ref(false)
  const projectError = ref('')
  const formError = ref('')
  const historyError = ref('')
  const runError = ref('')
  const historyVersion = ref(0)
  const runVersion = ref(0)
  const projectId = computed(() => project.value?.id)
  const activeRunId = computed(() => runs.value.find(isActive)?.id)
  const hasActiveRun = computed(() => activeRunId.value !== undefined)
  const runId = computed({
    get: () => run.value?.id ?? '',
    set: (id) => { run.value = runs.value.find((item) => item.id === id) ?? null },
  })

  async function loadProjects() {
    const page = nextProjectPage.value
    if (page === null || loadingProjects.value) return
    loadingProjects.value = true
    projectError.value = ''
    try {
      const result = await api.projects(page)
      const known = new Set(projects.value.map(({ id }) => id))
      projects.value.push(...result.items.filter(({ id }) => !known.has(id)))
      project.value ??= projects.value[0] ?? null
      nextProjectPage.value = result.page + 1 < result.totalPages ? result.page + 1 : null
    } catch (error) {
      projectError.value = errorMessage(error)
    } finally {
      loadingProjects.value = false
    }
  }

  async function importProject(url: string) {
    if (registering.value) return false
    registering.value = true
    formError.value = ''
    try {
      const saved = await api.register(url)
      projects.value.unshift(saved)
      project.value = saved
      await startAnalysis(saved.id)
      return true
    } catch (error) {
      formError.value = errorMessage(error)
      return false
    } finally {
      registering.value = false
    }
  }

  async function startAnalysis(id: string) {
    starting.value = true
    runError.value = ''
    try {
      const started = await api.start(id)
      if (projectId.value !== id) return
      updateRun(started)
      run.value = started
    } catch (error) {
      if (projectId.value !== id) return
      if (error instanceof ApiError && error.code === 'analysis_already_active') {
        historyVersion.value++
      } else {
        runError.value = errorMessage(error)
      }
    } finally {
      starting.value = false
    }
  }

  function updateRun(updated: AnalysisRun) {
    const index = runs.value.findIndex(({ id }) => id === updated.id)
    if (index < 0) runs.value.unshift(updated)
    else runs.value[index] = updated
  }

  let historySignal: AbortSignal | undefined
  async function loadRuns(id: string, page: number, signal: AbortSignal) {
    loadingRuns.value = true
    historyError.value = ''
    try {
      const result = await api.runs(id, page, signal)
      if (signal.aborted) return
      if (page === 0) {
        const selected = run.value
        runs.value = result.items
        if (selected && !result.items.some(({ id: saved }) => saved === selected.id)) {
          runs.value.unshift(selected)
        }
        run.value ??= runs.value[0] ?? null
      } else {
        const known = new Set(runs.value.map(({ id }) => id))
        runs.value.push(...result.items.filter(({ id }) => !known.has(id)))
      }
      nextRunPage.value = result.page + 1 < result.totalPages ? result.page + 1 : null
    } catch (error) {
      if (!signal.aborted) historyError.value = errorMessage(error)
    } finally {
      if (!signal.aborted) loadingRuns.value = false
    }
  }

  watch([projectId, historyVersion], ([id], [oldId], onCleanup) => {
    const controller = new AbortController()
    historySignal = controller.signal
    onCleanup(() => controller.abort())
    if (id !== oldId) {
      runs.value = []
      run.value = null
      runError.value = ''
    }
    nextRunPage.value = null
    if (id) void loadRuns(id, 0, controller.signal)
  })

  function watchRun(id: string, selected: string, poll: boolean, onCleanup: (fn: () => void) => void) {
    const controller = new AbortController()
    let timer: ReturnType<typeof setTimeout> | undefined
    onCleanup(() => {
      controller.abort()
      clearTimeout(timer)
    })
    async function refresh() {
      try {
        const next = await api.run(id, selected, controller.signal)
        if (controller.signal.aborted) return
        if (runId.value === next.id) run.value = next
        updateRun(next)
        if (poll && isActive(next)) timer = setTimeout(refresh, 1500)
      } catch (error) {
        if (!controller.signal.aborted) runError.value = errorMessage(error)
      }
    }
    void refresh()
  }

  watch([projectId, runId, runVersion], ([id, selected], [_oldProject, oldRun], onCleanup) => {
    if (selected !== oldRun && selected) runError.value = ''
    if (id && selected && run.value?.projectId === id && !isActive(run.value)) {
      watchRun(id, selected, false, onCleanup)
    }
  })

  watch([projectId, activeRunId, runVersion], ([id, active], _, onCleanup) => {
    if (id && active && runs.value.some((item) => item.id === active && item.projectId === id)) {
      watchRun(id, active, true, onCleanup)
    }
  })

  function loadOlderRuns() {
    const id = projectId.value
    const page = nextRunPage.value
    if (id && historySignal && page !== null && !loadingRuns.value) {
      void loadRuns(id, page, historySignal)
    }
  }

  onMounted(loadProjects)
  return {
    projects, project, runs, run, runId, nextProjectPage, nextRunPage,
    loadingProjects, loadingRuns, registering, starting, hasActiveRun,
    projectError, formError, historyError, runError,
    loadProjects, importProject, startAnalysis, loadOlderRuns,
    retryHistory: () => historyVersion.value++,
    retryRun: () => { runError.value = ''; runVersion.value++ },
  }
}
