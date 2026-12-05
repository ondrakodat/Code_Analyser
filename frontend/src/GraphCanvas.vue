<script setup lang="ts">
import cytoscape from 'cytoscape'
import type { Core } from 'cytoscape'
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { Graph } from './graphs'

const props = defineProps<{
  graph: Graph
  selected: string
  pathNodes: readonly string[]
  pathEdges: readonly string[]
}>()
const emit = defineEmits<{ select: [id: string] }>()
const host = ref<HTMLDivElement | null>(null)
const zoom = ref(100)
let cy: Core | undefined
let resize: ResizeObserver | undefined
let signature = ''

function highlight() {
  const graph = cy
  if (!graph) return
  graph.batch(() => {
    graph.elements('.focused, .path-step').removeClass('focused path-step')
    if (props.selected) graph.$id(props.selected).addClass('focused')
    for (const id of [...props.pathNodes, ...props.pathEdges]) graph.$id(id).addClass('path-step')
  })
}

function draw() {
  const graph = cy
  if (!graph) return
  const { nodes, edges } = props.graph
  const next = JSON.stringify([nodes.map(({ id }) => id), edges.map(({ id }) => id)])
  if (next === signature) return
  signature = next
  graph.batch(() => {
    graph.elements().remove()
    graph.add([
      ...nodes.map((node) => ({ group: 'nodes' as const, data: node })),
      ...edges.map((edge) => ({ group: 'edges' as const, data: edge })),
    ])
  })
  if (nodes.length > 35 || edges.length > 180) {
    graph.layout({ name: 'grid', avoidOverlap: true, spacingFactor: 1.3, padding: 45 }).run()
  } else {
    graph.layout({
      name: 'cose', animate: false, randomize: true, nodeDimensionsIncludeLabels: true,
      nodeOverlap: 18, idealEdgeLength: () => 110, numIter: 450, padding: 45,
    }).run()
  }
  highlight()
}

function zoomBy(multiplier: number) {
  if (!cy) return
  cy.zoom({
    level: cy.zoom() * multiplier,
    renderedPosition: { x: cy.width() / 2, y: cy.height() / 2 },
  })
}

function center() {
  const graph = cy
  const selected = graph?.$id(props.selected)
  if (!graph || !selected?.length) return
  if (graph.zoom() < .9) graph.zoom(.9)
  graph.center(selected)
}
defineExpose({ center })

onMounted(() => {
  if (!host.value) return
  cy = cytoscape({
    container: host.value,
    minZoom: .12,
    maxZoom: 3,
    boxSelectionEnabled: false,
    hideEdgesOnViewport: true,
    autounselectify: true,
    style: [
      {
        selector: 'node',
        style: {
          width: 124, height: 34, shape: 'round-rectangle',
          'background-color': '#1b2938', 'border-color': '#52637a', 'border-width': 1,
          label: 'data(label)', color: '#edf3fc', 'font-size': 13,
          'font-family': 'Cascadia Code, Consolas, monospace', 'font-weight': 'bold',
          'text-valign': 'center', 'text-halign': 'center', 'text-wrap': 'ellipsis', 'text-max-width': '108px',
        },
      },
      {
        selector: 'node[group = "CONTROLLER"], node[group = "SERVICE"]',
        style: { 'background-color': '#173d36', 'border-color': '#43957e' },
      },
      {
        selector: 'node[group = "ENTITY"], node[group = "REPOSITORY"]',
        style: { 'background-color': '#273455', 'border-color': '#6889cb' },
      },
      {
        selector: 'node[group = "PACKAGE"], node[group = "MAVEN"], node[group = "GRADLE"]',
        style: { 'background-color': '#25324b', 'border-color': '#758ebf' },
      },
      {
        selector: 'edge',
        style: {
          width: 1.4, 'curve-style': 'bezier', 'target-arrow-shape': 'triangle',
          'line-color': '#57718d', 'target-arrow-color': '#57718d',
        },
      },
      {
        selector: 'edge[kind = "EXTENDS"], edge[kind = "IMPLEMENTS"], edge[kind = "DEPENDS_ON"]',
        style: { 'line-color': '#70acd6', 'target-arrow-color': '#70acd6' },
      },
      {
        selector: 'edge[kind = "IMPLEMENTS"], edge[kind = "AGGREGATES"], edge[kind = "INCLUDES"], edge[kind = "INHERITS"]',
        style: { 'line-style': 'dashed' },
      },
      { selector: 'node.path-step', style: { 'border-width': 2, 'border-color': '#f5cb78' } },
      { selector: 'edge.path-step', style: { width: 3, 'line-color': '#f5cb78', 'target-arrow-color': '#f5cb78' } },
      { selector: 'node.focused', style: { 'background-color': '#276354', 'border-width': 2, 'border-color': '#80efd4' } },
    ],
  })
  cy.on('tap', 'node', (event) => emit('select', event.target.id()))
  cy.on('zoom', () => { if (cy) zoom.value = Math.round(cy.zoom() * 100) })
  resize = new ResizeObserver(() => cy?.resize())
  resize.observe(host.value)
  draw()
})

watch(() => props.graph, draw)
watch(() => [props.selected, props.pathNodes, props.pathEdges], highlight)
onBeforeUnmount(() => {
  resize?.disconnect()
  cy?.destroy()
  cy = undefined
})
</script>

<template>
  <div class="graph-canvas canvas-grid">
    <div ref="host" class="graph-host" aria-hidden="true"></div>
    <div class="graph-controls" role="group" aria-label="Graph viewport">
      <button class="secondary" type="button" aria-label="Zoom out" :disabled="zoom <= 12" @click="zoomBy(1 / 1.25)">−</button>
      <span class="zoom-level">{{ zoom }}%</span>
      <button class="secondary" type="button" aria-label="Zoom in" :disabled="zoom >= 300" @click="zoomBy(1.25)">+</button>
      <button class="secondary" type="button" @click="cy?.fit(undefined, 45)">Fit</button>
      <button v-if="selected" class="secondary" type="button" @click="center">Focus selection</button>
    </div>
  </div>
</template>
