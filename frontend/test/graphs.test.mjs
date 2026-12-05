import assert from 'node:assert/strict'
import test from 'node:test'
import { classGraph, moduleGraph, packageGraph } from '../src/graphs.ts'
import { cyclicGroups, dependencyPath, graphWindow } from '../src/graph-navigation.ts'

const architecture = {
  components: [
    { id: 'controller', qualifiedName: 'shop.web.OrderController', path: 'web/Order.java', layer: 'CONTROLLER' },
    { id: 'nested', qualifiedName: 'shop.web.OrderController.Payload', path: 'web/Order.java', layer: 'OTHER' },
    { id: 'service', qualifiedName: 'shop.core.OrderService', path: 'core/Order.java', layer: 'SERVICE' },
    { id: 'default', qualifiedName: 'Entry', path: 'Entry.java', layer: 'OTHER' },
  ],
  relationships: [
    { fromComponentId: 'controller', toComponentId: 'service', kind: 'FIELD_TYPE' },
    { fromComponentId: 'controller', toComponentId: 'service', kind: 'FIELD_TYPE' },
    { fromComponentId: 'nested', toComponentId: 'service', kind: 'FIELD_TYPE' },
    { fromComponentId: 'controller', toComponentId: 'nested', kind: 'RETURN_TYPE' },
  ],
}

test('class graph combines repeat evidence without discarding relationship kinds', () => {
  const graph = classGraph(architecture)
  assert.equal(graph.nodes.find(({ id }) => id === 'nested').label, 'Payload')
  assert.equal(graph.edges.length, 3)
  assert.equal(graph.edges.find(({ source, kind }) => source === 'controller' && kind === 'FIELD_TYPE').count, 2)
})

test('package graph uses declared packages for nested types and counts cross-package links', () => {
  const files = new Map([
    ['web/Order.java', { packageName: 'shop.web' }],
    ['core/Order.java', { packageName: 'shop.core' }],
    ['Entry.java', { packageName: '' }],
  ])
  const { graph, members } = packageGraph(architecture, files)
  assert.equal(members.get('package:shop.web').length, 2)
  assert.equal(graph.nodes.find(({ id }) => id === 'package:').label, '(default package)')
  assert.equal(graph.edges.length, 1)
  assert.equal(graph.edges[0].count, 3)
})

test('module graph distinguishes internal declarations, platforms, and structural links', () => {
  const graph = moduleGraph({
    modules: [{ id: 'root', name: 'shop', tool: 'MAVEN' }, { id: 'core', name: 'core', tool: 'MAVEN' }],
    dependencies: [
      { fromModuleId: 'root', toModuleId: 'core', targetKind: 'INTERNAL', platform: false },
      { fromModuleId: 'core', toModuleId: 'root', targetKind: 'INTERNAL', platform: true },
      { fromModuleId: 'core', toModuleId: null, targetKind: 'EXTERNAL', platform: false },
    ],
    moduleLinks: [{ fromModuleId: 'root', toModuleId: 'core', kind: 'AGGREGATES' }],
  })
  assert.deepEqual(graph.edges.map(({ kind }) => kind), ['DEPENDS_ON', 'PLATFORM', 'AGGREGATES'])
})

function graphFixture(nodeCount, links) {
  return {
    nodes: Array.from({ length: nodeCount }, (_, index) => ({ id: String(index) })),
    edges: links.map(([source, target], index) => ({ id: `edge-${index}`, source: String(source), target: String(target) })),
  }
}

test('dependency path takes the shortest route in the declared direction', () => {
  const graph = graphFixture(6, [[0, 1], [1, 2], [2, 4], [0, 3], [3, 4], [4, 5]])
  assert.deepEqual(dependencyPath(graph, '0', '4'), { nodes: ['0', '3', '4'], edges: ['edge-3', 'edge-4'] })
  assert.equal(dependencyPath(graph, '4', '0'), null)
  assert.equal(dependencyPath(graph, '4', 'removed'), null)
})

test('cycle groups contain mutually reachable elements and self-links', () => {
  const graph = graphFixture(5, [[0, 1], [1, 0], [1, 2], [2, 2], [2, 3]])
  assert.deepEqual(cyclicGroups(graph), [['0', '1'], ['2']])
})

test('large graph windows keep off-page paths visible and limit dense edges', () => {
  const links = Array.from({ length: 60 }, (_, source) =>
    Array.from({ length: 25 }, (_, target) => [source, target]),
  ).flat()
  links.push([138, 139])
  const graph = graphFixture(140, links)
  const path = dependencyPath(graph, '138', '139')
  const window = graphWindow(graph, 0, '138', path, null)
  assert.equal(window.nodes.length, 82)
  assert.equal(window.edges.length, 420)
  assert.equal(window.edges[0].id, path.edges[0])

  const search = graphWindow(graph, 0, '', null, new Set(['139']))
  assert.deepEqual(search.nodes.map(({ id }) => id), ['138', '139'])
  assert.equal(search.edges.length, 1)
})
