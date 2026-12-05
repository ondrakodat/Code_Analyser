# Security boundaries

## Repository access

The API accepts repository URLs as untrusted input. Project registration stores metadata. Only the repository engine initiates Git connections during import.

- Accept HTTPS on port 443 and match the host exactly against `IMPORT_ALLOWED_HOSTS`, which defaults to `github.com`. Import paths use slash-separated repository namespace and name segments made of ASCII letters, numbers, periods, underscores and hyphens. Reject credentials, query strings, fragments, dot segments and IP literals.
- The HTTP connector uses the validated DNS answers for its socket connection, preserves TLS hostname and certificate verification, and rejects redirects. Import requests use direct HTTPS and ignore system proxy settings and inherited Git credentials. Private, loopback, link-local and other non-public network ranges are blocked for IPv4 and IPv6. [OWASP SSRF prevention guidance](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html) · [IANA IPv4 registry](https://www.iana.org/assignments/iana-ipv4-special-registry) · [IANA IPv6 registry](https://www.iana.org/assignments/iana-ipv6-special-registry)
- The JGit importer fetches a depth-one snapshot of the remote `HEAD` into a bare repository. It accepts only the Git discovery and upload-pack HTTP routes for the validated repository. Submodules and LFS objects stay unfetched. The transfer is limited to 16 MiB, 25,000 Git objects and 4 MiB per object. Connect and idle timeouts are five seconds, with a 30-second budget for the import.

## Snapshot and analysis

- Use a private, server-created temporary directory for each run. Restrict the file interface to regular files in the selected commit. Reject unsafe paths and skip symbolic links and submodule entries. Keep repository paths separate from host filesystem paths.
- The scanner caps a snapshot at 10,000 regular files, 20,000 tree entries, 64 MiB of summed blob sizes, 32 directory levels and 1,024 path bytes. It stores counts and up to 100 safe repository-relative manifest paths. The Git response and object counts also bound the pack and its index in temporary storage.
- Java analysis reads UTF-8 blobs from the selected commit. It attempts up to 300 files and 8 MiB of UTF-8 input per run, with a 128 KiB source cap per file. The result is capped at 256 KiB per file and 4 MiB per run. It records counts for malformed or skipped files. Source text, literal values and raw parser diagnostics stay out of the result.
- Dependency analysis reads up to 120 Maven and Gradle manifests from Git, with 128 KiB per manifest and 4 MiB of input per run. Maven XML excludes DTDs and external access. Gradle scripts and TOML catalogs are parsed as data. Output is capped at 150 modules, 2,000 dependency edges and 500 module links.
- Architecture analysis reuses the bounded Java parse result. It exports up to 500 types, 500 HTTP mappings, 2,000 type relationships and 500 findings. Only supported literal paths are exported from mapping expressions. Header, parameter and response condition values stay out of the result.
- Execution-flow analysis reuses the bounded Java and Spring results. It retains up to 1,200 declarations, 2,500 grouped calls and 1,000 unresolved site examples. Evidence includes source positions, safe symbols and structural receiver facts.
- Treat manifests, source files and documentation as data. Use parsers that disable external lookups and arbitrary object construction. Static analysis must never run builds, repository scripts, package installation, Git hooks or application code.
- Git handles close before workspace cleanup. The importer deletes its own temporary directory without following links after success, cancellation or failure. Docker Compose gives the backend a disposable 64 MiB filesystem for temporary storage. When running directly on the host, use the operating system's temporary-file cleanup for directories left by abrupt process termination.
- The database admits up to 20 queued and active imports across service instances. Each instance has one serial import worker. Self-hosted or shared deployments should use separate egress rules that restrict imports to the approved Git providers.

## Stored and displayed data

- Persist bounded, typed metadata, sanitized file references and structured findings. Exclude credentials, environment variable values, raw source excerpts, and raw parser errors from reports and public API responses. Escape text at display time.
- Use stable error codes and safe messages for users. Logs can include a run ID and operational diagnostics with sensitive fields removed. Keep URL credentials and raw repository contents out of logs.
- Public imports use anonymous access. When private imports are added, obtain least-privilege credentials from the configured secret store and scope each credential to its approved provider and repository. Keep credentials separate from URLs and analysis records.
- Enforce project and result access controls before using the service with data restricted to specific users. Apply admission limits when enabling shared access to keep queued imports within worker capacity.

## Runtime profiling

Runtime profiling requires an explicit request and a separate, disposable execution environment. Run builds and workloads on dedicated isolated workers with CPU, memory, process, storage and wall-clock limits. Use an unprivileged user, default-deny network access, and dedicated inputs. Keep the host filesystem, host container socket, service credentials and the analysis database outside the workload's reach. Record the workload and environment alongside measurements. [Docker resource controls](https://docs.docker.com/engine/containers/resource_constraints/) and [container restrictions](https://docs.docker.com/reference/cli/docker/container/run)

## Verification in later phases

Use controlled fixtures to verify that import rejects disallowed destinations, enforces resource limits, ignores links and submodules, keeps credentials out of outputs, and cleans up interrupted runs. Verify permission, network and resource enforcement before enabling any runtime profiling. Keep import and profiling disabled until their respective boundary checks pass.
