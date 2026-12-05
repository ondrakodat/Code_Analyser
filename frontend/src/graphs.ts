import type { Architecture, Component, Dependencies, JavaFile } from './analysis-model'

export interface GraphNode {
  id: string
  label: string
  name: string
  group: string
}

export interface GraphEdge {
  id: string
  source: string
  target: string
  kind: string
  count: number
}

export interface Graph {
  nodes: GraphNode[]
  edges: GraphEdge[]
}

function shortName(qualifiedName: string) {
  return qualifiedName.slice(qualifiedName.lastIndexOf('.') + 1)
}

function combineEdges(edges: Omit<GraphEdge, 'id' | 'count'>[]) {
  const grouped = new Map<string, GraphEdge>()
  for (const edge of edges) {
    const id = JSON.stringify([edge.source, edge.target, edge.kind])
    const existing = grouped.get(id)
    if (existing) existing.count++
    else grouped.set(id, { ...edge, id, count: 1 })
  }
  return [...grouped.values()]
}

export function classGraph(model: Architecture): Graph {
  return {
    nodes: model.components.map((component) => ({
      id: component.id,
      label: shortName(component.qualifiedName),
      name: component.qualifiedName,
      group: component.layer,
    })),
    edges: combineEdges(model.relationships.map((relationship) => ({
      source: relationship.fromComponentId,
      target: relationship.toComponentId,
      kind: relationship.kind,
    }))),
  }
}

export function packageGraph(model: Architecture, files: ReadonlyMap<string, JavaFile>) {
  const members = new Map<string, Component[]>()
  const packages = new Map<string, string>()
  for (const component of model.components) {
    const file = files.get(component.path)
    if (!file) continue
    // The source declaration also covers nested types and default package files.
    const id = `package:${file.packageName}`
    packages.set(component.id, id)
    const group = members.get(id) ?? []
    group.push(component)
    members.set(id, group)
  }
  const graph: Graph = {
    nodes: [...members.keys()].map((id) => {
      const name = id.slice('package:'.length) || '(default package)'
      return { id, label: shortName(name), name, group: 'PACKAGE' }
    }),
    edges: combineEdges(model.relationships.flatMap((relationship) => {
      const source = packages.get(relationship.fromComponentId)
      const target = packages.get(relationship.toComponentId)
      return source && target && source !== target ? [{ source, target, kind: relationship.kind }] : []
    })),
  }
  return { graph, members }
}

export function moduleGraph(model: Dependencies): Graph {
  const nodes = model.modules.map((module) => {
    const label = module.name || module.directory || '(root)'
    return {
      id: module.id,
      label,
      name: module.group && module.name ? `${module.group}:${module.name}` : label,
      group: module.tool,
    }
  })
  const dependencies = model.dependencies.flatMap((dependency) =>
    dependency.targetKind === 'INTERNAL' && dependency.toModuleId
      ? [{ source: dependency.fromModuleId, target: dependency.toModuleId, kind: dependency.platform ? 'PLATFORM' : 'DEPENDS_ON' }]
      : [],
  )
  const links = model.moduleLinks.map((link) => ({
    source: link.fromModuleId,
    target: link.toModuleId,
    kind: link.kind,
  }))
  return { nodes, edges: combineEdges([...dependencies, ...links]) }
}
