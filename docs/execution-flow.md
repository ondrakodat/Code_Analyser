# Execution flow

The worker builds the call model from the Java declarations, method call sites and Spring mappings of the imported Git commit. It writes the model in the same transaction as the successful run. New analysis runs publish the graph through `GET /api/v1/projects/{projectId}/analyses/{analysisId}/execution`.

| Response field | Contents |
| --- | --- |
| `methods` | Method and constructor declarations with a snapshot-local ID, owner, parameter types, layer and source position. IDs use the repository-relative file and declaration position to distinguish overloads and duplicate type names across files. |
| `calls` | Directed edges between declarations with provenance, evidence, a representative call position and the number of matching sites. |
| `entryPoints` | Spring mapping details from the architecture model and the matched handler ID, or null if the handler is unavailable. |
| `unresolved` | A bounded sample of unsupported or ambiguous call sites. When the declared receiver can be identified, the sample includes its type and layer. |
| `coverage` | Counts of discovered method declarations and observed, linked, unresolved and omitted call sites. Source coverage, architecture coverage and result limits have separate indicators. |

Calls with the same caller, target, origin and evidence are combined. `observedSites` is the sum of `linkedSites`, `unresolvedSites` and `omittedSites`. Calls outside an exported method contribute to the unresolved total. Values can be partial if limits or invalid source prevented a full analysis.

Queued, failed and older runs without the model return `404 execution_flow_unavailable`. Older Java, dependency and architecture results remain independently readable. Runs with no Java declarations return an empty model.

## Evidence and limits

- **Static** identifies the mapping from a known Spring entry point to its exported handler and a narrow set of directly identifiable source targets. Call edges use this origin for unique zero-argument calls to private, final or static methods on the lexical owner, or a zero-argument call through explicit `super` to a matching declaration in the direct parent.
- **Inferred** links a candidate from the lexical or declared receiver and a matching argument count. This includes field and parameter types, directly named local types and arity matches for regular or varargs declarations. Competing declarations remain unresolved.
- **Runtime-confirmed** is reserved for observed execution. Static imports produce static and inferred results. The runtime profiler must provide trace evidence before any edge can be marked runtime-confirmed.

This model provides possible call paths through retained declarations. It cannot establish actual ordering, which branches run, or the concrete implementation selected by dynamic dispatch, reflection, Spring injection or proxies. Lambda calls are retained as deferred sites without an outgoing execution edge. Method references, constructor invocations, arbitrary local-variable types, chained receiver expressions, transitive inheritance and external library implementations are outside the current analysis. A known repository receiver with a missing declaration can indicate an inferred repository boundary. Actual SQL, network calls and database access require additional evidence. [Java language specification on method invocation](https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.12)

The model retains at most 1,200 declarations, 2,500 grouped edges, and 1,000 unresolved site examples per run. Mapped handler declarations are given priority. It reads the existing bounded AST results and performs no additional repository access. [Source coverage](java-source.md) · [Spring mappings](architecture-analysis.md)
