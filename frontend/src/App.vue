<script setup lang="ts">
import { defineAsyncComponent, ref } from 'vue'
import { count, date, languageName, repositoryName, words } from './format'
import { useWorkspace } from './workspace'

const exampleUrl = 'https://github.com/spring-projects/spring-petclinic'
const GraphExplorer = defineAsyncComponent(() => import('./GraphExplorer.vue'))
const repositoryUrl = ref('')
const repositoryInput = ref<HTMLInputElement | null>(null)
const {
  projects, project, runs, run, runId, nextProjectPage, nextRunPage,
  loadingProjects, loadingRuns, registering, starting, hasActiveRun,
  projectError, formError, historyError, runError,
  loadProjects, importProject, startAnalysis, loadOlderRuns, retryHistory, retryRun,
} = useWorkspace()

async function submit() {
  if (await importProject(repositoryUrl.value.trim())) repositoryUrl.value = ''
}

function useExample() {
  repositoryUrl.value = exampleUrl
  repositoryInput.value?.focus()
}
</script>

<template>
  <header class="topbar">
    <div class="brand">
      <span class="brand-mark" aria-hidden="true">⌘</span>
      <span>Code<span class="brand-accent"> Visualiser</span></span>
    </div>
    <span class="topbar-label">Architecture workspace</span>
    <span class="topbar-meta"><i></i> Static analysis</span>
  </header>

  <div class="workspace">
    <aside class="sidebar" aria-label="Repository navigation">
      <form class="import-form" @submit.prevent="submit">
        <label for="repository">Import a repository</label>
        <input
          id="repository" ref="repositoryInput" v-model="repositoryUrl" type="url" required
          placeholder="https://github.com/owner/repo" autocomplete="off" spellcheck="false"
          :aria-describedby="formError ? 'import-error' : undefined"
        >
        <button class="primary" type="submit" :disabled="registering">
          {{ registering ? 'Submitting…' : 'Analyse repository' }} <span aria-hidden="true">↗</span>
        </button>
        <p v-if="formError" id="import-error" class="inline-error" role="alert">{{ formError }}</p>
        <button v-else class="text-button example" type="button" @click="useExample">Use Spring Petclinic example</button>
      </form>

      <nav class="repository-nav" aria-label="Repositories">
        <h2 class="section-label">Repositories</h2>
        <p v-if="loadingProjects && !projects.length" class="muted" role="status">Loading repositories…</p>
        <p v-else-if="!projects.length && !projectError" class="muted">No repositories yet.</p>
        <ul v-if="projects.length" class="repository-list">
          <li v-for="item in projects" :key="item.id">
            <button type="button" :aria-current="project?.id === item.id ? 'true' : undefined" @click="project = item">
              <span class="repo-mark" aria-hidden="true"></span>
              <span class="repo-name">{{ repositoryName(item.repositoryUrl) }}</span>
            </button>
          </li>
        </ul>
        <p v-if="projectError" class="inline-error" role="alert">{{ projectError }}</p>
        <button
          v-if="nextProjectPage !== null && (projects.length || projectError)" type="button"
          class="text-button" :disabled="loadingProjects" @click="loadProjects"
        >{{ projectError ? 'Retry repositories' : 'More repositories' }}</button>
      </nav>
    </aside>

    <main class="main">
      <template v-if="project">
        <header class="project-header">
          <div class="project-identity">
            <p class="section-label">Repository</p>
            <h1>{{ repositoryName(project.repositoryUrl) }}</h1>
            <a class="repository-url" :href="project.repositoryUrl" target="_blank" rel="noopener noreferrer">
              {{ project.repositoryUrl }} <span aria-hidden="true">↗</span>
            </a>
          </div>
          <button
            type="button" class="secondary" :disabled="starting || hasActiveRun"
            @click="startAnalysis(project.id)"
          >{{ starting ? 'Queuing…' : 'Run analysis' }}</button>
        </header>

        <section class="project-body" aria-label="Analysis">
          <div class="run-toolbar">
            <label for="history">Snapshot</label>
            <select id="history" v-model="runId" :disabled="!runs.length">
              <option value="" disabled>{{ loadingRuns ? 'Loading runs…' : 'No analysis runs' }}</option>
              <option v-for="item in runs" :key="item.id" :value="item.id">
                {{ item.commitId?.slice(0, 7) ?? words(item.status) }} · {{ date(item.requestedAt) }}
              </option>
            </select>
            <button
              v-if="nextRunPage !== null" class="text-button" type="button"
              :disabled="loadingRuns" @click="loadOlderRuns"
            >Older runs</button>
            <span v-if="run" class="status-chip" :data-status="run.status" role="status">{{ words(run.status) }}</span>
          </div>
          <div v-if="historyError" class="notice" role="alert">{{ historyError }}
            <button type="button" class="text-button" @click="retryHistory">Retry history</button>
          </div>
          <div v-if="runError" class="notice" role="alert">{{ runError }}
            <button v-if="run" type="button" class="text-button" @click="retryRun">Refresh snapshot</button>
          </div>

          <div v-if="run?.metadata" class="snapshot-summary">
            <div><span class="section-label">Branch</span><strong>{{ run.metadata.defaultBranch || 'Unknown' }}</strong></div>
            <div><span class="section-label">Files</span><strong>{{ count(run.metadata.fileCount) }}</strong></div>
            <div v-if="Object.keys(run.metadata.languages).length">
              <span class="section-label">Languages by file count</span>
              <strong>{{ Object.entries(run.metadata.languages).sort((a, b) => b[1] - a[1]).slice(0, 4)
                .map(([language, files]) => `${languageName(language)} ${count(files)}`).join(' · ') }}</strong>
            </div>
          </div>
          <section v-if="run?.status === 'FAILED'" class="empty-state canvas-grid">
            <div class="empty-icon" aria-hidden="true">!</div>
            <h2>Analysis failed</h2>
            <p>{{ run.failureCode ? words(run.failureCode) : 'The import could not be completed.' }}</p>
          </section>
          <section v-else-if="run?.status !== 'SUCCEEDED'" class="empty-state canvas-grid">
            <div class="empty-icon" aria-hidden="true">⌘</div>
            <h2>{{ run ? 'Preparing snapshot' : loadingRuns ? 'Loading analysis history' : 'No snapshot selected' }}</h2>
            <p>{{ run ? 'The workspace updates as the import progresses.' : 'Run an analysis to inspect this repository.' }}</p>
          </section>
          <GraphExplorer v-else :key="run.id" :project-id="project.id" :run-id="run.id" />
        </section>
      </template>
      <section v-else class="welcome empty-state canvas-grid">
        <div class="empty-icon" aria-hidden="true">⌘</div>
        <h1>Explore a codebase</h1>
        <p>Import a public Git repository to inspect its structure, relationships and build dependencies.</p>
        <button type="button" class="secondary" @click="repositoryInput?.focus()">Enter repository URL <span aria-hidden="true">↑</span></button>
      </section>
    </main>
  </div>
</template>
