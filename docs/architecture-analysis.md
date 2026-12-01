# Architecture analysis

The worker models Java types, Spring HTTP mappings and relationships from the same commit as the [Java source analysis](java-source.md). It stores the model with the completed run.

## Read a model

`GET /api/v1/projects/{projectId}/analyses/{analysisId}/architecture` returns the fields below.

| Field | Contents |
| --- | --- |
| `coverage` | Java source coverage, the number of types discovered in parsed files and whether architecture limits omitted results. |
| `components` | Types with a stable ID for the snapshot, source location, layer and classification evidence. |
| `endpoints` | HTTP methods and paths, handling types, controller IDs, handler positions and whether extra conditions were declared. A null path or an `UNKNOWN` method indicates an unresolved expression. |
| `relationships` | Local type references in inheritance, field types, method parameters or return types. Each relationship carries source evidence. |
| `findings` | Possible layer direction problems, field injection and duplicate mappings, with evidence and an explanation. |

A run that is pending, failed or predates the architecture analyzer returns `404 architecture_unavailable`. Analyzed repositories without Java types return an empty model. Previous import results remain available on their existing endpoints.

## Layers, routes and relationships

The model recognizes Spring controllers, services, repositories, configuration and components. Spring Data repository interfaces can be recognized by a supported direct supertype. JPA entities are distinct from embeddables and mapped superclasses. Conventional package segments provide weaker layer hints. [Spring component stereotypes](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/stereotype/Component.html) · [Spring Data repository interfaces](https://docs.spring.io/spring-data/jpa/reference/repositories/definition.html)

The analyzer joins type-level and method-level mappings declared with `RequestMapping` and the standard method shortcuts. `RESPONSE_BODY` identifies handlers with a REST controller, response-body annotation or `ResponseEntity` return type. Other recognized handlers use `MVC`. Literal paths support simple path variables and wildcard patterns. Dynamic expressions and regular expression constraints are unresolved. The model records the presence of header, query, media-type or version conditions. [Spring request mapping reference](https://docs.spring.io/spring/reference/7.0/web/webmvc/mvc-controller/ann-requestmapping.html)

Relationships use matching import, package and nested type names in the parsed files. Overloaded targets, runtime wiring, inherited mappings and custom composed annotations are outside the model.

## Quality findings and limits

- `LAYER_DIRECTION` flags a direct type reference between explicitly recognized layers, such as a controller referencing a repository. Package conventions alone do not trigger this finding.
- `FIELD_INJECTION` identifies a supported injection annotation on a field.
- `DUPLICATE_HTTP_MAPPING` flags matching methods and literal paths in the same source tree. Mappings that declare extra conditions are excluded from this check.

These are static findings to review against the application's deployment and configuration. Each run exports up to 500 types, 500 endpoint entries, 2,000 relationships and 500 findings. Each mapping contributes up to 16 literal path alternatives and each file contributes up to 200 endpoints. [Repository security boundaries](security.md)
