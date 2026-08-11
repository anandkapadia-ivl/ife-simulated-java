# Security and Safety

## Intended use

This project exists for one purpose: to generate known-correct, reproducible forensic artifacts
(logs, heap dumps, thread dumps) and matching ground-truth answer files, so that the separate
incident-analysis tool IFE v1.0 can be tested against them and its findings compared to a known
answer key. It is intended for authorized local testing of IFE v1.0 only, run by someone who
understands that it will deliberately consume memory, CPU, and threads on the machine it runs on.

It is not an incident-response tool, not a load-testing tool for arbitrary applications, and not
a general-purpose chaos-engineering framework. Its scenarios exist to be captured and analyzed,
not to be left running.

## Must never run against production systems

This application must never be deployed into, pointed at, or run anywhere near a production
system, a production network, or any system holding real customer or live data. It has no
legitimate production use case: every scenario it runs is a deliberately triggered defect
(unbounded memory retention, a genuine thread deadlock, a resource-pool exhaustion pattern)
inside its own process, with no value outside of generating test artifacts.

## Local-only usage

The application binds to `127.0.0.1:8080` by default, not to `0.0.0.0` or any externally
reachable interface. It is designed to be reached only from the same machine it runs on (or via
explicit port forwarding that an operator sets up themselves, which is outside the scope of this
project and not recommended). There is no authentication layer in front of the REST API — its
loopback-only binding is the primary access control, and it should not be exposed beyond that
boundary.

## Resource risks

Each scenario deliberately consumes memory, CPU, and/or threads:

- `JAVA-MEM-REFERENCE-LEAK-001` grows live JVM heap usage without bound for as long as it is
  active, up to the 300-second auto-stop watchdog and the job's `max_process_memory` (3GB) limit.
- `JAVA-CONC-THREAD-DEADLOCK-001` permanently blocks two worker threads for the duration it is
  active.
- `JAVA-POOL-CONNECTION-EXHAUSTION-001` holds all connections in a fixed-size mock pool and blocks
  additional caller threads until they time out.

Capturing artifacts at the sizes configured for this job (500MB per artifact type, within a 1GB
job ceiling and a 2GB system-wide immutable ceiling) additionally consumes significant disk I/O
and disk space, and heap dump calibration for large targets can be CPU- and memory-intensive in
its own right. This job's runtime limits also permit up to `max_threads_or_workers: 300` and
`max_disk_usage: 50GB`.

**Do not run this application on a shared machine, a resource-constrained machine, or any host
where uncontrolled memory growth, blocked threads, or large disk writes could affect other
workloads.** Run it on a dedicated, disposable local or test machine/VM with adequate free
memory, CPU headroom, and disk space (including the `minimum_free_disk_reserve: 5GB` this job
requires to remain free after a run's estimated output).

## Kill switch and cleanup

- `POST /api/v1/scenarios/reset` force-stops any active scenario run immediately, independent of
  its normal stop flow. Use this if a scenario needs to be halted unconditionally.
- `scripts/stop -RunId <id> [-KillProcess]` stops the active scenario for a run and, with
  `-KillProcess`, also terminates the application process itself using the PID file written by
  `scripts/start`.
- `scripts/cleanup -RunId <id> [-Purge]` clears a run's runtime temp scratch by default, or, with
  `-Purge`, deletes the entire run directory — a destructive, irreversible operation that the
  script warns about before proceeding.

Operators should treat the kill switch and stop/cleanup scripts as the standard way to end a
scenario cleanly, rather than killing the process externally, except as a last resort.

## Prohibited production usage

This application enforces its non-production intent in code, not only in this document. At
startup it reads `IFE_ENVIRONMENT_NAME` (default `local`) and refuses to start — throwing at
startup with a non-zero exit code, before binding any port — if that value contains, case-
insensitively, any of the following substrings:

- `production`
- `prod`
- `customer`
- `live`

This check exists specifically so that this application cannot be accidentally started against
an environment labeled as production-like, even if someone attempted to run it there. Combined
with the `127.0.0.1`-only binding, the `ENABLE_IFE_SIMULATION=true` opt-in required for any
scenario to start, and the absence of any outbound network calls, real database, real broker, or
real credentials anywhere in the codebase (the connection-pool scenario's `MockConnectionPool` is
purely in-process and never touches a real database), this application has no path by which it
could act on, or connect to, a real production system.
