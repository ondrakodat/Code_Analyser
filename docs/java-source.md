# Java source analysis

The worker analyzes Java source from the same commit it uses for [repository metadata](imports.md). The analyzer uses JavaParser with the Java 25 language level. Each successful run stores the source results and their coverage in PostgreSQL.

## Read source results

`GET /api/v1/projects/{projectId}/analyses/{analysisId}/java?page=0&size=20` returns the coverage summary and a page of analyzed source files ordered by repository-relative path. Pagination uses the same bounds as the [project API](api.md). `totalElements` counts the saved file results.

| Summary field | Meaning |
| --- | --- |
| `discoveredFiles` | Regular Java files in the selected commit |
| `parsedFiles` | Files parsed and included in the result |
| `invalidFiles` | Files with unsupported syntax or invalid UTF-8 |
| `skippedFiles` | Files excluded by input, path or output limits |
| `complete` | Whether every discovered file was included |

Each item has a `path`, `packageName`, `imports`, `types` and `calls`. The default package uses an empty string. A successful import with zero Java files returns zero counts and an empty page.

- Imports include the declared name, static and wildcard flags, and source position.
- Types include classes, interfaces, enums, records and annotations, along with directly declared inheritance and interface names. Fields, record components, enum constants, constructors and methods have their own results.
- Call sites include the method name, argument count, position and a simple receiver hint when available. They reference an enclosing callable by position when that declaration was exported. Calls inside lambda bodies carry an `insideLambda` flag. Positions are one-based.
- New results distinguish implicit calls, explicit `this` or `super`, fields, named receivers, typed parameters and unsupported expressions. Method declarations also indicate whether they are static, private or final. These facts help identify candidates for a call graph.

The analyzer records lexical declarations and call sites. Type resolution, overload selection and runtime dispatch are outside this result. The stored metadata contains names and positions. Source text, comments, literal values and raw parser errors are excluded.

## Availability and limits

Runs that are still pending, failed, or completed before source analysis return `404` with `java_source_unavailable`. Earlier runs remain available through the import API. Submit a new run to analyze the current default branch.

The analyzer attempts at most 300 Java files and reads up to 8 MiB of UTF-8 input per run, with a 128 KiB limit per file. It exports up to 2,000 declarations, imports and call sites combined per file, with 256 KiB of output per file and 4 MiB per run. It exports relative paths using ASCII letters, numbers, periods, underscores and hyphens in path segments. [Repository security boundaries](security.md)
