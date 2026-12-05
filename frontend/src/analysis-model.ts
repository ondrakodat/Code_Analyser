export interface Position {
  line: number
  column: number
}

export interface Component {
  id: string
  path: string
  qualifiedName: string
  kind: string
  position: Position
  layer: string
  evidenceKind: string
  evidence: string | null
}

export interface Relationship {
  fromComponentId: string
  toComponentId: string
  kind: string
  memberName: string | null
  position: Position
}

export interface Endpoint {
  componentId: string
  handlerName: string
  position: Position
  method: string
  path: string | null
  kind: string
  conditional: boolean
}

export interface Finding {
  code: string
  componentId: string
  position: Position
  evidence: string
  message: string
}

export interface Architecture {
  coverage: { source: SourceSummary; discoveredTypes: number; truncated: boolean }
  components: Component[]
  endpoints: Endpoint[]
  relationships: Relationship[]
  findings: Finding[]
}

export interface BuildModule {
  id: string
  tool: string
  directory: string
  manifestPath: string
  group: string | null
  name: string | null
  version: string | null
}

export interface Dependency {
  fromModuleId: string
  toModuleId: string | null
  targetKind: 'INTERNAL' | 'EXTERNAL' | 'UNRESOLVED'
  group: string | null
  name: string | null
  version: string | null
  configuration: string
  reference: string | null
  platform: boolean
}

export interface Dependencies {
  coverage: { discoveredManifests: number; parsedManifests: number; truncated: boolean; invalidManifests: number; skippedManifests: number }
  modules: BuildModule[]
  dependencies: Dependency[]
  moduleLinks: { fromModuleId: string; toModuleId: string; kind: string }[]
  cycles: string[][]
}

export interface SourceSummary {
  discoveredFiles: number
  parsedFiles: number
  complete: boolean
  invalidFiles: number
  skippedFiles: number
}

export interface Callable {
  kind: string
  name: string
  parameterTypes: string[]
  returnType: string | null
  position: Position
}

export interface JavaType {
  qualifiedName: string
  position: Position
  annotations: string[]
  fields: { name: string; type: string | null; position: Position }[]
  callables: Callable[]
}

export interface JavaFile {
  path: string
  packageName: string
  types: JavaType[]
}
