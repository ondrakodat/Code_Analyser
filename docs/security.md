# Security boundaries

## Repository access

The API accepts repository URLs as untrusted input. Project registration stores metadata. Only the repository engine initiates Git connections during import.

- Accept HTTPS on port 443 and require an exact match against a configured Git host allowlist. Begin with `github.com` and allow operators to add supported public providers. Reject URLs containing user information, query strings, fragments or IP literals.
- Enforce the destination policy at connection time for IPv4 and IPv6. Restrict importer egress to approved public Git destinations and deny private, loopback, link-local and other non-public addresses. Disable redirects and preserve TLS certificate and hostname verification. [OWASP SSRF prevention guidance](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html)
- Use a shallow JGit clone without a worktree and read files as Git objects at the resolved commit. Disable submodule cloning and leave Git LFS pointers unresolved. A shallow clone limits history depth. Enforce independent byte and time limits. [JGit clone API](https://download.eclipse.org/jgit/site/6.4.0.202211300538-r/org.eclipse.jgit/apidocs/org.eclipse.jgit/org/eclipse/jgit/api/CloneCommand.html)

## Snapshot and analysis

- Use a private, server-created temporary directory for each run. Restrict the file interface to regular files in the selected commit. Reject unsafe paths and skip symbolic links and submodule entries. Keep repository paths separate from host filesystem paths.
- Enforce limits during transfer and analysis for downloaded bytes, local storage, file count, individual files, expanded data, execution time, and worker concurrency. Cancel an import or analysis when a hard limit is reached and record a safe failure code. Configure concrete defaults and test the limits when adding import.
- Treat manifests, source files and documentation as data. Use parsers that disable external lookups and arbitrary object construction. Static analysis must never run builds, repository scripts, package installation, Git hooks or application code.
- Close Git handles before cleanup. Delete only the run directory and avoid following links. Clean up after success, cancellation and failure, and reclaim stale workspaces after worker interruption.

## Stored and displayed data

- Persist bounded, typed metadata, sanitized file references and structured findings. Exclude credentials, environment variable values, raw source excerpts, and raw parser errors from reports and public API responses. Escape text at display time.
- Use stable error codes and safe messages for users. Logs can include a run ID and operational diagnostics with sensitive fields removed. Keep URL credentials and raw repository contents out of logs.
- Public imports use anonymous access. When private imports are added, obtain least-privilege credentials from the configured secret store and scope each credential to its approved provider and repository. Keep credentials separate from URLs and analysis records.
- Enforce project and result access controls before using the service with data restricted to specific users. Apply admission limits when enabling shared access to keep queued imports within worker capacity.

## Runtime profiling

Runtime profiling requires an explicit request and a separate, disposable execution environment. Run builds and workloads on dedicated isolated workers with CPU, memory, process, storage and wall-clock limits. Use an unprivileged user, default-deny network access, and dedicated inputs. Keep the host filesystem, host container socket, service credentials and the analysis database outside the workload's reach. Record the workload and environment alongside measurements. [Docker resource controls](https://docs.docker.com/engine/containers/resource_constraints/) and [container restrictions](https://docs.docker.com/reference/cli/docker/container/run)

## Verification in later phases

Use controlled fixtures to verify that import rejects disallowed destinations, enforces resource limits, ignores links and submodules, keeps credentials out of outputs, and cleans up interrupted runs. Verify permission, network and resource enforcement before enabling any runtime profiling. Keep import and profiling disabled until their respective boundary checks pass.
