<script setup lang="ts">
import { computed } from 'vue'
import type { Architecture, Component, Dependencies, JavaType } from './analysis-model'
import { count, words } from './format'
import type { Graph, GraphNode } from './graphs'

const props = defineProps<{
  node: GraphNode
  graph: Graph
  architecture?: Architecture
  dependencies?: Dependencies
  source?: JavaType
  sourceLoading: boolean
  sourceError: string
  packageMembers?: Component[]
}>()
const emit = defineEmits<{ select: [id: string]; openClass: [id: string]; retrySource: [] }>()
const relatedNames = computed(() => new Map(props.graph.nodes.map(({ id, name }) => [id, name])))
const connections = computed(() => props.graph.edges.flatMap((edge) => {
  const outgoing = edge.source === props.node.id
  if (!outgoing && edge.target !== props.node.id) return []
  return [{ ...edge, outgoing, other: outgoing ? edge.target : edge.source }]
}))
const component = computed(() => props.architecture?.components.find(({ id }) => id === props.node.id))
const routes = computed(() => props.architecture?.endpoints.filter(({ componentId }) => componentId === props.node.id) ?? [])
const findings = computed(() => props.architecture?.findings.filter(({ componentId }) => componentId === props.node.id) ?? [])
const module = computed(() => props.dependencies?.modules.find(({ id }) => id === props.node.id))
const declarations = computed(() => props.dependencies?.dependencies.filter(({ fromModuleId }) => fromModuleId === props.node.id) ?? [])
</script>

<template>
  <div class="element-details">
    <header>
      <p class="section-label">{{ component ? words(component.kind) : words(node.group) }}</p>
      <h3>{{ node.name }}</h3>
    </header>

    <template v-if="component">
      <dl class="element-meta">
        <div><dt>Source</dt><dd><code>{{ component.path }}:{{ component.position.line }}</code></dd></div>
        <div><dt>Layer</dt><dd>{{ words(component.layer) }}</dd></div>
        <div v-if="component.evidence">
          <dt>{{ words(component.evidenceKind) }}</dt><dd>{{ component.evidence }}</dd>
        </div>
      </dl>
      <p v-if="sourceLoading" class="muted" role="status">Loading Java declarations…</p>
      <p v-else-if="sourceError" class="inline-error" role="alert">
        {{ sourceError }} <button type="button" class="text-button" @click="emit('retrySource')">Retry source</button>
      </p>
      <details v-if="source?.callables.length" open>
        <summary>Methods and constructors <span>{{ count(source.callables.length) }}</span></summary>
        <ul class="inspector-list">
          <li v-for="callable in source.callables" :key="`${callable.position.line}:${callable.position.column}`">
            <code>{{ callable.name }}({{ callable.parameterTypes.join(', ') }})</code>
            <small>{{ callable.returnType || words(callable.kind) }} · line {{ callable.position.line }}</small>
          </li>
        </ul>
      </details>
      <details v-if="source?.fields.length">
        <summary>Fields <span>{{ count(source.fields.length) }}</span></summary>
        <ul class="inspector-list">
          <li v-for="field in source.fields" :key="`${field.position.line}:${field.position.column}`">
            <code>{{ field.name }}</code>
            <small>{{ field.type || 'Field' }} · line {{ field.position.line }}</small>
          </li>
        </ul>
      </details>
      <details v-if="routes.length">
        <summary>HTTP mappings <span>{{ count(routes.length) }}</span></summary>
        <ul class="inspector-list">
          <li v-for="(route, index) in routes" :key="index">
            <code>{{ route.method }} {{ route.path ?? '(unresolved)' }}</code>
            <small>{{ route.handlerName }} · line {{ route.position.line }}</small>
          </li>
        </ul>
      </details>
      <details v-if="findings.length">
        <summary>Architecture findings <span>{{ count(findings.length) }}</span></summary>
        <ul class="inspector-list">
          <li v-for="(finding, index) in findings" :key="index">
            <strong>{{ words(finding.code) }}</strong>
            <small>{{ finding.message }} (line {{ finding.position.line }})</small>
          </li>
        </ul>
      </details>
    </template>

    <details v-if="packageMembers" open>
      <summary>Types <span>{{ count(packageMembers.length) }}</span></summary>
      <ul class="inspector-list">
        <li v-for="member in packageMembers" :key="member.id">
          <button type="button" class="inspector-link" @click="emit('openClass', member.id)">
            {{ member.qualifiedName }} <span aria-hidden="true">↗</span>
          </button>
        </li>
      </ul>
    </details>

    <template v-if="module">
      <dl class="element-meta">
        <div><dt>Manifest</dt><dd><code>{{ module.manifestPath }}</code></dd></div>
        <div><dt>Directory</dt><dd><code>{{ module.directory || '/' }}</code></dd></div>
        <div v-if="module.version"><dt>Version</dt><dd>{{ module.version }}</dd></div>
      </dl>
      <details v-if="declarations.length">
        <summary>Declared dependencies <span>{{ count(declarations.length) }}</span></summary>
        <ul class="inspector-list">
          <li v-for="(dependency, index) in declarations" :key="index">
            <code>{{ [dependency.group, dependency.name].filter(Boolean).join(':') || dependency.reference || '(unresolved)' }}</code>
            <small>{{ words(dependency.targetKind) }} · {{ dependency.configuration }}{{ dependency.version ? ` · ${dependency.version}` : '' }}</small>
          </li>
        </ul>
      </details>
    </template>

    <details open>
      <summary>Connections <span>{{ count(connections.length) }}</span></summary>
      <p v-if="!connections.length" class="muted empty-connections">No connections match the current filters.</p>
      <ul v-else class="inspector-list">
        <li v-for="connection in connections" :key="connection.id">
          <button type="button" class="inspector-link" @click="emit('select', connection.other)">
            <span aria-hidden="true">{{ connection.outgoing ? '→' : '←' }}</span>
            {{ relatedNames.get(connection.other) }}
          </button>
          <small>{{ connection.outgoing ? 'Outgoing' : 'Incoming' }} · {{ words(connection.kind) }}{{ connection.count > 1 ? ` × ${count(connection.count)}` : '' }}</small>
        </li>
      </ul>
    </details>
  </div>
</template>
