# Architecture

## Component overview

The application is a single Spring Boot process organized into layers: a REST API layer, an
application/orchestration service, the three scenario implementations, their supporting
domain/mock objects, native diagnostic collectors, and correlation/manifest writers that persist
everything to a per-run directory on disk.

```mermaid
flowchart TB
    subgraph API["API layer"]
        A1["POST /api/v1/scenarios/{id}/start"]
        A2["POST /api/v1/scenarios/{id}/capture"]
        A3["POST /api/v1/scenarios/{id}/stop"]
        A4["POST /api/v1/scenarios/reset"]
        A5["GET /api/v1/runs/{runId}/status"]
        A6["GET /api/v1/runs/{runId}/artifacts"]
        A7["POST /api/v1/runs/{runId}/validate"]
        A8["GET /health"]
    end

    subgraph ORCH["Application / orchestration service"]
        O1["Scenario lifecycle manager\n(single-active-run guard,\nwatchdog registration)"]
        O2["Preflight checker\n(size ceilings, disk reserve,\ntotal-output check)"]
    end

    subgraph SCEN["Scenario implementations"]
        S1["ReferenceLeakScenario"]
        S2["ThreadDeadlockScenario"]
        S3["ConnectionExhaustionScenario"]
    end

    subgraph DOMAIN["Domain / mocks"]
        D1["ReferenceLeakRegistry\n(static ConcurrentHashMap)"]
        D2["DeadlockCoordinator\n(ReentrantLock pair)"]
        D3["MockConnectionPool\n(in-process, fixed size)"]
    end

    subgraph DIAG["Diagnostics collectors"]
        C1["HotSpotDiagnosticMXBean.dumpHeap\n(.hprof, calibrated)"]
        C2["ThreadMXBean.dumpAllThreads\n(.jstack, as-captured)"]
        C3["Structured log writer\n(JSON Lines .log, as-captured)"]
        C4["generate_synthetic_artifacts.py\n(exact-byte-size synthetic artifacts)"]
    end

    subgraph WRITE["Correlation / manifest writers"]
        W1["artifact-manifest.json"]
        W2["source-correlation-map.json"]
        W3["checksums.sha256"]
        W4["expected-findings.json"]
        W5["generation-report.json /\nvalidation-report.json"]
        W6["process-metadata.json /\nscenario-timeline.json /\nmetrics.json"]
    end

    subgraph DISK["Run directory on disk"]
        R1["generated-runs/RUN-.../"]
    end

    A1 --> O1
    A2 --> O2 --> DIAG
    A3 --> O1
    A4 --> O1
    A5 --> O1
    A6 --> W1
    A7 --> W5
    O1 --> S1
    O1 --> S2
    O1 --> S3
    S1 --> D1
    S2 --> D2
    S3 --> D3
    DIAG --> WRITE
    WRITE --> R1
```

## Scenario lifecycle (sequence)

The following sequence applies to any of the three scenarios; it is shown here for a generic
scenario invocation.

```mermaid
sequenceDiagram
    actor Operator
    participant API as API layer
    participant Orch as Orchestration service
    participant Scen as Scenario implementation
    participant Diag as Diagnostics collectors
    participant Synth as generate_synthetic_artifacts.py
    participant Disk as Run directory

    Operator->>API: POST /api/v1/scenarios/{id}/start
    API->>Orch: validate ENABLE_IFE_SIMULATION, no other ACTIVE run
    Orch->>Disk: create generated-runs/<run-id>/ (config, artifacts, manifests, ground-truth, reports, runtime)
    Orch->>Scen: activate scenario
    Scen->>Scen: start workload (worker/holder threads, lock acquisition, registry inserts)
    Orch->>Orch: register duration watchdog (300s auto-stop)
    Orch-->>Operator: {runId, scenarioId, correlationId, status: ACTIVE, runDirectory}

    Note over Scen: workload runs, threshold/duration wait\n(leak grows, deadlock persists, pool stays exhausted)

    Operator->>API: POST /api/v1/scenarios/{id}/capture {runId, artifacts, sizes, mode}
    API->>Orch: run preflight (per-artifact ceiling, total output, disk reserve)
    Orch->>Diag: capture native artifacts\n(dumpHeap, dumpAllThreads, log writer)
    Diag->>Disk: write artifacts/native/{memory,execution-state,logs,optional}/
    Orch->>Synth: generate synthetic size-stress artifacts for same run
    Synth->>Disk: write artifacts/synthetic-size-stress/{memory,execution-state,logs}/
    Orch->>Disk: write manifests/artifact-manifest.json, source-correlation-map.json, checksums.sha256
    Orch->>Disk: write ground-truth/expected-findings.json
    Orch->>Disk: write reports/generation-report.json
    Orch-->>Operator: capture result

    Operator->>API: POST /api/v1/runs/{runId}/validate
    API->>Disk: re-check artifact files against manifest (existence, size, checksum)
    API->>Disk: write reports/validation-report.json
    API-->>Operator: validation result

    Operator->>API: POST /api/v1/scenarios/{id}/stop {runId}
    API->>Orch: stop scenario
    Orch->>Scen: deactivate
    Scen->>Scen: release locks / stop threads / release pool connections
    Orch-->>Operator: stopped

    Operator->>Operator: scripts/cleanup [-Purge]
    Note over Disk: clears runtime/ scratch, or deletes\nthe entire run directory if -Purge
```

## Correlation flow

Every run is identified by three related identifiers that are propagated consistently through
every artifact the run produces, so that a log line, a thread name, an exception, a manifest
entry, and a ground-truth record can all be traced back to the same run and the same scenario:

- **`run_id`** — format `RUN-<yyyyMMdd-HHmmss>-<4-digit-seq>` (e.g. `RUN-20260808-113000-0001`).
  Assigned when a scenario is started, and used as the run directory name
  (`generated-runs/<run_id>/`).
- **`scenario_id`** — one of the three fixed scenario IDs (for example
  `JAVA-MEM-REFERENCE-LEAK-001`), fixed for the lifetime of the run.
- **`correlation_id`** — format `CORR-<run_id>` (e.g. `CORR-RUN-20260808-113000-0001`), derived
  deterministically from the run ID.

These three identifiers appear together in:
- Every structured log line written during the run (fields `run_id`, `scenario_id`,
  `correlation_id`, alongside `event_id` such as `IFE_SCENARIO_JAVA_REFERENCE_LEAK_001`).
- Worker/holder thread names are scenario-specific and unique within the process
  (`ife-worker-refleak-<n>`, `ife-worker-deadlock-A`/`-B`, `ife-pool-holder-<n>`), so a thread
  dump captured during the run can be matched to the active scenario without ambiguity even
  without reading the log.
- Scenario-specific exception types (`IfeDeadlockDetectedException`,
  `IfePoolStarvationException`) and marker types (`IfeLeakMarker`, `IfePoolStarvationMarker`),
  which appear in logs and, where applicable, in heap dump object graphs.
- `manifests/artifact-manifest.json` and `manifests/source-correlation-map.json`, which record,
  for every artifact file produced, which run, scenario, and correlation ID it belongs to, and
  which native or synthetic collector produced it.
- `ground-truth/expected-findings.json`, which records the expected scenario ID, category,
  marker/exception/thread-name signatures, and source locations that IFE v1.0's findings should
  be compared against for that specific run.

This means any artifact file, taken in isolation, carries enough embedded identifying
information (in its content, its filename, or the manifest referencing it) to be unambiguously
traced back to the run and scenario that produced it.

## Safety architecture

Four independent mechanisms bound what this application is allowed to do, described in more
detail in `SECURITY_AND_SAFETY.md`:

- **Startup guard** — at application startup, `IFE_ENVIRONMENT_NAME` (default `local`) is
  checked case-insensitively for the substrings `production`, `prod`, `customer`, and `live`; if
  any match, the application throws and exits with a non-zero status before it ever binds a
  port or accepts a request. Separately, no scenario can be started unless
  `ENABLE_IFE_SIMULATION=true` is set in the process environment (checked on every
  `POST /api/v1/scenarios/{id}/start`, returning `403` otherwise); `/health` is exempt from this
  check and always responds.
- **Watchdog** — every active scenario run is registered against a shared duration watchdog with
  a 300-second (`max_scenario_duration_seconds`) ceiling; when it elapses, the watchdog force-stops
  the scenario (releasing locks, threads, and pool connections) regardless of whether an operator
  ever calls `stop` manually. A shared thread/worker ceiling (`max_threads_or_workers: 300`) is
  also enforced so a scenario cannot spawn unbounded worker threads.
- **Kill switch** — `POST /api/v1/scenarios/reset` force-stops any active run immediately,
  independent of the normal `stop` flow, for use when a scenario needs to be halted
  unconditionally. `scripts/stop` and `scripts/cleanup` provide the same capability from the
  command line, with `-KillProcess` and `-Purge` options respectively for the most forceful cases.
- **Isolated execution enforcement** — the orchestration service holds a single "active run"
  guard: a request to start a scenario while another is `ACTIVE` is rejected with `409`, so at
  most one scenario's workload (leak growth, deadlock, pool exhaustion) is ever running in the
  process at once. This bounds the worst-case combined resource impact of this application to
  whatever a single scenario can do, never the sum of all three.
