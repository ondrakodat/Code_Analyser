<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { JavaType } from './analysis-model'
import GraphCanvas from './GraphCanvas.vue'
import GraphInspector from './GraphInspector.vue'
import { useSnapshotGraphs } from './graph-data'
import { cyclicGroups, dependencyPath, GRAPH_PAGE_SIZE, graphWindow } from './graph-navigation'
import { classGraph, moduleGraph, packageGraph } from './graphs'
import type { Graph, GraphNode } from './graphs'
import { count, words } from './format'

const props = defineProps<{ projectId: string; runId: string }>()
const modes = [
  { id: 'classes', label: 'Classes' },
  { id: 'packages', label: 'Packages' },
  { id: 'modules', label: 'Modules' },
] as const
type Mode = typeof modes[number]['id']
const mode = ref<Mode>('classes')
const query = ref('')
const group = ref('')
const hiddenKinds = ref<string[]>([])
const selected = ref('')
const target = ref('')
const cycle = ref('')
const page = ref(0)
const canvas = ref<InstanceType<typeof GraphCanvas>>()
const { architecture, dependencies, source } = useSnapshotGraphs(props.projectId, props.runId)
const { data: architectureData } = architecture
const { data: dependencyData } = dependencies
const { loading: sourceLoading, error: sourceError } = source

const classModel = computed(() => architectureData.value ? classGraph(architectureData.value) : undefined)
const packageModel = computed(() => architectureData.value && source.data.value
  ? packageGraph(architectureData.value, source.data.value)
  : undefined)
const moduleModel = computed(() => dependencyData.value ? moduleGraph(dependencyData.value) : undefined)
const model = computed(() => {
  if (mode.value === 'modules') return moduleModel.value
  return mode.value === 'packages' ? packageModel.value?.graph : classModel.value
})
const loading = computed(() => mode.value === 'modules'
  ? dependencies.loading.value
  : architecture.loading.value || (mode.value === 'packages' && sourceLoading.value))
const error = computed(() => mode.value === 'modules'
  ? dependencies.error.value
  : architecture.error.value || (mode.value === 'packages' ? sourceError.value : ''))
const coverage = computed(() => {
  if (mode.value === 'modules') {
    const data = dependencyData.value?.coverage
    if (data && (data.truncated || data.parsedManifests < data.discoveredManifests)) {
      return `Partial build coverage · ${count(data.parsedManifests)} of ${count(data.discoveredManifests)} manifests parsed`
    }
  } else {
    const data = architectureData.value?.coverage
    if (data && (data.truncated || !data.source.complete)) {
      return `Partial Java coverage · ${count(data.source.parsedFiles)} of ${count(data.source.discoveredFiles)} files parsed`
    }
  }
  return ''
})

const groups = computed(() => [...new Set(model.value?.nodes.map(({ group }) => group))].sort())
const kinds = computed(() => [...new Set(model.value?.edges.map(({ kind }) => kind))].sort())
const filtered = computed<Graph>(() => {
  const nodes = model.value?.nodes.filter((node) => !group.value || group.value === node.group) ?? []
  const ids = new Set(nodes.map(({ id }) => id))
  const hidden = new Set(hiddenKinds.value)
  const edges = model.value?.edges.filter((edge) =>
    ids.has(edge.source) && ids.has(edge.target) && !hidden.has(edge.kind)) ?? []
  return { nodes, edges }
})
const byId = computed(() => new Map(filtered.value.nodes.map((node) => [node.id, node])))
const sortedNodes = computed(() => [...filtered.value.nodes].sort((a, b) => a.name.localeCompare(b.name)))
const sourceTypes = computed(() => {
  const result = new Map<string, JavaType>()
  if (!source.data.value || !architectureData.value) return result
  for (const component of architectureData.value.components) {
    const item = source.data.value.get(component.path)?.types.find((type) =>
      type.qualifiedName === component.qualifiedName &&
      type.position.line === component.position.line &&
      type.position.column === component.position.column)
    if (item) result.set(component.id, item)
  }
  return result
})
const needle = computed(() => query.value.trim().toLowerCase())
const matches = computed(() => {
  if (!needle.value) return sortedNodes.value
  return sortedNodes.value.filter((node) => node.name.toLowerCase().includes(needle.value) ||
    (mode.value === 'classes' &&
      sourceTypes.value.get(node.id)?.callables.some((item) => item.name.toLowerCase().includes(needle.value))))
})
const matchIds = computed(() => needle.value ? new Set(matches.value.map(({ id }) => id)) : null)
const pageCount = computed(() => Math.max(1, Math.ceil(matches.value.length / GRAPH_PAGE_SIZE)))
const pageItems = computed(() => matches.value.slice(page.value * GRAPH_PAGE_SIZE, (page.value + 1) * GRAPH_PAGE_SIZE))
const activeNode = computed(() => byId.value.get(selected.value))
const path = computed(() => selected.value && target.value
  ? dependencyPath(filtered.value, selected.value, target.value)
  : null)
const cycles = computed(() => {
  if (mode.value !== 'modules') return cyclicGroups(filtered.value)
  if (hiddenKinds.value.includes('DEPENDS_ON')) return []
  if (!group.value) return dependencyData.value?.cycles ?? []
  const { nodes, edges } = filtered.value
  return cyclicGroups({ nodes, edges: edges.filter(({ kind }) => kind === 'DEPENDS_ON') })
})
const activeCycle = computed(() => cycle.value ? cycles.value[Number(cycle.value)] ?? [] : [])
const highlight = computed(() => {
  if (path.value) return path.value
  const nodes = activeCycle.value
  const ids = new Set(nodes)
  const edges = filtered.value.edges.filter((edge) =>
    ids.has(edge.source) && ids.has(edge.target) && (mode.value !== 'modules' || edge.kind === 'DEPENDS_ON'))
  return { nodes, edges: edges.map(({ id }) => id) }
})
const drawing = computed(() => graphWindow(
  { nodes: sortedNodes.value, edges: filtered.value.edges }, page.value, selected.value, highlight.value, matchIds.value,
))

function load() {
  if (mode.value === 'modules') void dependencies.load()
  else {
    void architecture.load()
    if (mode.value === 'packages') void source.load()
  }
}

function optionName(node: GraphNode) {
  return node.name === node.label ? node.label : `${node.label} · ${node.name}`
}

function changeMode(next: Mode) {
  if (mode.value === next) return
  mode.value = next
  query.value = ''
  group.value = ''
  hiddenKinds.value = []
  selected.value = ''
  target.value = ''
  cycle.value = ''
  page.value = 0
}

async function select(id: string, recenter = false) {
  if (selected.value !== id) {
    selected.value = id
    target.value = ''
    cycle.value = ''
  }
  if (id && mode.value === 'classes') void source.load()
  if (recenter) {
    await nextTick()
    canvas.value?.center()
  }
}

function inspectClass(id: string) {
  changeMode('classes')
  void select(id, true)
}

function toggleKind(kind: string) {
  hiddenKinds.value = hiddenKinds.value.includes(kind)
    ? hiddenKinds.value.filter((hidden) => hidden !== kind)
    : [...hiddenKinds.value, kind]
  cycle.value = ''
}

watch(mode, load, { immediate: true })
watch(needle, (value) => {
  page.value = 0
  if (value && mode.value === 'classes') void source.load()
})
watch(group, () => {
  page.value = 0
  cycle.value = ''
  if (!byId.value.has(selected.value)) selected.value = ''
  if (!selected.value || !byId.value.has(target.value)) target.value = ''
})
watch(target, (value) => { if (value) cycle.value = '' })
</script>

<template>
  <section class="explorer" aria-labelledby="explorer-title">
    <header class="explorer-header">
      <div>
        <h2 id="explorer-title">Architecture explorer</h2>
        <p v-if="coverage" class="coverage">{{ coverage }}</p>
      </div>
      <div class="graph-tabs" role="group" aria-label="Graph view">
        <button
          v-for="item in modes" :key="item.id" type="button" :aria-pressed="item.id === mode"
          @click="changeMode(item.id)"
        >{{ item.label }}</button>
      </div>
    </header>

    <div v-if="loading && !model" class="graph-message canvas-grid" role="status">Loading graph data…</div>
    <div v-else-if="error" class="graph-message canvas-grid" role="alert">
      <p>{{ error }}</p>
      <button type="button" class="secondary" @click="load">Retry graph</button>
    </div>
    <div v-else-if="model && !model.nodes.length" class="graph-message canvas-grid">
      {{ mode === 'modules' ? 'No Maven or Gradle modules in this snapshot.' : 'No Java types in this snapshot.' }}
    </div>
    <template v-else-if="model">
      <div class="graph-toolbar">
        <input
          v-model="query" type="search" aria-label="Search elements" spellcheck="false"
          :placeholder="mode === 'classes' ? 'Search classes or methods…' : `Search ${mode}…`"
        >
        <div v-if="groups.length > 1" class="graph-label">
          <label for="graph-group">{{ mode === 'modules' ? 'Build tool' : 'Layer' }}</label>
          <select id="graph-group" v-model="group">
            <option value="">All</option>
            <option v-for="item in groups" :key="item" :value="item">{{ words(item) }}</option>
          </select>
        </div>
        <details v-if="kinds.length" class="edge-filter">
          <summary>Relationships <span>{{ kinds.length - hiddenKinds.length }}/{{ kinds.length }}</span></summary>
          <div class="edge-options">
            <label v-for="kind in kinds" :key="kind">
              <input type="checkbox" :checked="!hiddenKinds.includes(kind)" @change="toggleKind(kind)">
              {{ words(kind) }}
            </label>
          </div>
        </details>
        <div v-if="cycles.length" class="graph-label">
          <label for="graph-cycle">Cycles</label>
          <select id="graph-cycle" v-model="cycle" @change="target = ''">
            <option value="">None selected</option>
            <option v-for="(members, index) in cycles" :key="index" :value="String(index)">
              {{ byId.get(members[0])?.label }} · {{ count(members.length) }} {{ members.length === 1 ? 'element' : 'elements' }}
            </option>
          </select>
        </div>
      </div>

      <div class="explorer-body">
        <div class="graph-panel">
          <GraphCanvas
            v-if="drawing.nodes.length" ref="canvas" :key="mode" :graph="drawing"
            :selected="selected" :path-nodes="highlight.nodes" :path-edges="highlight.edges" @select="select"
          />
          <div v-else class="graph-message canvas-grid">
            {{ sourceLoading && needle ? 'Searching Java declarations…' : 'No elements match the current filters.' }}
          </div>
          <footer class="graph-footer" aria-live="polite">
            {{ count(drawing.nodes.length) }} of {{ count(filtered.nodes.length) }} elements shown ·
            {{ count(drawing.edges.length) }} of {{ count(filtered.edges.length) }} connections shown
          </footer>
        </div>

        <aside class="graph-inspector" aria-label="Inspect graph elements">
          <div class="node-picker">
            <label for="elements">{{ needle ? 'Search results' : 'Element' }} <span>{{ count(matches.length) }}</span></label>
            <select id="elements" :value="selected" @change="select(($event.target as HTMLSelectElement).value, true)">
              <option value="">Choose an element</option>
              <option
                v-if="activeNode && !pageItems.some(({ id }) => id === selected)" :value="selected"
              >{{ optionName(activeNode) }}</option>
              <option v-for="item in pageItems" :key="item.id" :value="item.id">{{ optionName(item) }}</option>
            </select>
            <p v-if="sourceLoading && needle && mode === 'classes'" class="muted" role="status">Searching Java declarations…</p>
            <p v-else-if="sourceError && needle && mode === 'classes'" class="inline-error" role="alert">
              {{ sourceError }} <button type="button" class="text-button" @click="source.load">Retry method search</button>
            </p>
            <div v-if="pageCount > 1" class="graph-pagination">
              <button type="button" class="secondary" aria-label="Previous elements" :disabled="page === 0" @click="page--">‹</button>
              <span>Page {{ page + 1 }} of {{ pageCount }}</span>
              <button type="button" class="secondary" aria-label="Next elements" :disabled="page + 1 >= pageCount" @click="page++">›</button>
            </div>
          </div>

          <template v-if="activeNode">
            <div v-if="sortedNodes.length > 1" class="path-picker">
              <label for="path-target">Dependency path from selection</label>
              <select id="path-target" v-model="target">
                <option value="">Choose a target</option>
                <option v-for="item in sortedNodes.filter(({ id }) => id !== selected)" :key="item.id" :value="item.id">{{ optionName(item) }}</option>
              </select>
              <ol v-if="path" class="inspector-list path-list" aria-label="Directed dependency path">
                <li v-for="id in path.nodes" :key="id">{{ byId.get(id)?.name }}</li>
              </ol>
              <p v-else-if="target" class="muted" role="status">No directed path with the current filters.</p>
            </div>
            <GraphInspector
              :key="activeNode.id" :node="activeNode" :graph="filtered"
              :architecture="mode === 'classes' ? architectureData : undefined"
              :dependencies="mode === 'modules' ? dependencyData : undefined"
              :package-members="mode === 'packages' ? packageModel?.members.get(activeNode.id) : undefined"
              :source="sourceTypes.get(activeNode.id)"
              :source-loading="mode === 'classes' && sourceLoading"
              :source-error="mode === 'classes' ? sourceError : ''"
              @select="select($event, true)" @open-class="inspectClass" @retry-source="source.load"
            />
          </template>
          <div v-else class="element-empty">
            <h3>Element details</h3>
            <p class="muted">Select a node in the graph or choose an element above.</p>
          </div>
        </aside>
      </div>
    </template>
  </section>
</template>
