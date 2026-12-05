import type { Graph, GraphEdge } from './graphs'

export const GRAPH_PAGE_SIZE = 80
const MAX_DRAWN_NODES = 100
const MAX_DRAWN_EDGES = 420

export interface DependencyPath {
  nodes: string[]
  edges: string[]
}

function outgoingEdges(graph: Graph) {
  const outgoing = new Map(graph.nodes.map(({ id }) => [id, [] as GraphEdge[]]))
  for (const edge of graph.edges) {
    if (outgoing.has(edge.target)) outgoing.get(edge.source)?.push(edge)
  }
  return outgoing
}

export function dependencyPath(graph: Graph, source: string, target: string): DependencyPath | null {
  const outgoing = outgoingEdges(graph)
  if (!outgoing.has(source) || !outgoing.has(target)) return null

  const previous = new Map<string, GraphEdge | null>([[source, null]])
  const pending = [source]
  for (let cursor = 0; cursor < pending.length && !previous.has(target); cursor++) {
    for (const edge of outgoing.get(pending[cursor]) ?? []) {
      if (previous.has(edge.target)) continue
      previous.set(edge.target, edge)
      pending.push(edge.target)
    }
  }
  if (!previous.has(target)) return null

  const nodes = [target]
  const edges: string[] = []
  for (let edge = previous.get(target); edge; edge = previous.get(edge.source)) {
    nodes.push(edge.source)
    edges.push(edge.id)
  }
  return { nodes: nodes.reverse(), edges: edges.reverse() }
}

export function cyclicGroups(graph: Graph): string[][] {
  const outgoing = outgoingEdges(graph)
  const incoming = new Map(graph.nodes.map(({ id }) => [id, [] as string[]]))
  for (const edges of outgoing.values()) {
    for (const edge of edges) incoming.get(edge.target)?.push(edge.source)
  }

  const seen = new Set<string>()
  const finishOrder: string[] = []
  function finish(id: string) {
    if (seen.has(id)) return
    seen.add(id)
    for (const edge of outgoing.get(id) ?? []) finish(edge.target)
    finishOrder.push(id)
  }
  for (const id of outgoing.keys()) finish(id)

  const groups: string[][] = []
  seen.clear()
  function collect(id: string, group: string[]) {
    if (seen.has(id)) return
    seen.add(id)
    group.push(id)
    for (const previous of incoming.get(id) ?? []) collect(previous, group)
  }
  for (const id of finishOrder.reverse()) {
    if (seen.has(id)) continue
    const group: string[] = []
    collect(id, group)
    if (group.length > 1 || outgoing.get(id)?.some(({ target }) => target === id)) groups.push(group)
  }
  return groups
}

export function graphWindow(
  graph: Graph,
  page: number,
  selected: string,
  path: DependencyPath | null,
  matches: ReadonlySet<string> | null,
): Graph {
  const byId = new Map(graph.nodes.map((node) => [node.id, node]))
  const candidates = matches ? graph.nodes.filter(({ id }) => matches.has(id)) : graph.nodes
  const start = page * GRAPH_PAGE_SIZE
  const pageIds = new Set(candidates.slice(start, start + GRAPH_PAGE_SIZE).map(({ id }) => id))
  const priorityNodes = [selected, ...(path?.nodes ?? []), ...pageIds].filter((id) => byId.has(id))
  const visible = new Set([...new Set(priorityNodes)].slice(0, MAX_DRAWN_NODES))
  if (matches) {
    for (const edge of graph.edges) {
      if (visible.size >= MAX_DRAWN_NODES) break
      if (pageIds.has(edge.source) && byId.has(edge.target)) visible.add(edge.target)
      if (visible.size >= MAX_DRAWN_NODES) break
      if (pageIds.has(edge.target) && byId.has(edge.source)) visible.add(edge.source)
    }
  }

  const pathEdges = new Set(path?.edges)
  const eligible = graph.edges.filter(({ source, target }) => visible.has(source) && visible.has(target))
  const priority = (edge: GraphEdge) =>
    pathEdges.has(edge.id) ? 2 : edge.source === selected || edge.target === selected ? 1 : 0
  return {
    nodes: graph.nodes.filter(({ id }) => visible.has(id)),
    edges: eligible.sort((a, b) => priority(b) - priority(a)).slice(0, MAX_DRAWN_EDGES),
  }
}
