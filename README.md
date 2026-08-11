# ife-java-1gb-simulator

## Purpose

`ife-java-1gb-simulator` is a standalone Java 21 / Spring Boot 3.3.4 Maven application that
deliberately triggers known runtime defects — a memory leak, a two-lock thread deadlock, and a
mock database connection-pool exhaustion — inside its own JVM process, captures forensic
artifacts (logs, heap dumps, thread dumps) from itself while the defect is active, and produces
ground-truth files describing exactly what each defect looks like.

It exists to generate known-correct test data. A separate, unrelated incident-analysis tool,
IFE v1.0, can then be pointed at the produced artifacts and its findings compared against the
`expected-findings.json` ground truth to verify that IFE v1.0 correctly detects the defect. This
repository does not contain IFE v1.0 and does not analyze anything itself — it only manufactures
realistic failure artifacts on demand.

This project is a test-data generator, not a production service. It refuses to start unless a
specific environment variable is set, and it refuses to start at all if it detects a
production-like environment name (see Safety Warning below).

## Prerequisites

- JDK 21 or later (the JVM diagnostic APIs used to capture heap and thread dumps —
  `HotSpotDiagnosticMXBean` and `ThreadMXBean` — are part of the standard HotSpot/OpenJDK
  distribution).
- Python 3.9 or later, needed only for `scripts/generate_synthetic_artifacts.py`, the exact-size
  synthetic artifact generator invoked by `scripts/capture`. No pip packages are required.
- No Maven installation is required — the project ships the Maven Wrapper (`mvnw` /
  `mvnw.cmd`), which downloads and runs the correct Maven version automatically.
- No Docker, database, or message broker is required. The connection-pool scenario uses an
  in-process mock pool only; nothing in this project makes outbound network calls.

## Build

From the repository root:

```bash
# Linux / macOS / Git Bash
./mvnw clean package
```

```powershell
# Windows cmd or PowerShell
mvnw.cmd clean package
```

Equivalent wrapper scripts are also provided:

```bash
./scripts/build.sh
```

```powershell
./scripts/build.ps1
```

The default `mvnw test` / `mvnw package` run excludes heavy/slow tests (those that actually
calibrate a heap dump toward ~500MB); see Troubleshooting and `ASSUMPTIONS.md` for how to run
them separately.

## Start

The application binds to `127.0.0.1:8080` by default and will not allow any scenario to start
unless `ENABLE_IFE_SIMULATION=true` is set (the `/health` endpoint works regardless of this
flag). It also reads `IFE_ENVIRONMENT_NAME` (default `local`) and refuses to start at all —
throwing at startup with a non-zero exit code — if that value contains, case-insensitively, any
of: `production`, `prod`, `customer`, `live`.

Using the provided script (recommended — it sets the required environment variables, launches
the app as a background process, writes its PID to `./ife-simulator.pid`, and polls `/health`
until the app reports `UP`):

```bash
./scripts/start.sh
```

```powershell
./scripts/start.ps1
```

Manually:

```bash
ENABLE_IFE_SIMULATION=true IFE_ENVIRONMENT_NAME=local ./mvnw spring-boot:run
```

```powershell
$env:ENABLE_IFE_SIMULATION = "true"
$env:IFE_ENVIRONMENT_NAME = "local"
mvnw.cmd spring-boot:run
```

## Scenario listing

List the available scenarios:

```
GET /api/v1/scenarios
```

There are exactly three scenarios, each identified by a fixed ID:

| Scenario ID | Name | Category |
|---|---|---|
| `JAVA-MEM-REFERENCE-LEAK-001` | Static Reference Leak (Unbounded Registry Retention) | memory-retention |
| `JAVA-CONC-THREAD-DEADLOCK-001` | Two-Lock Thread Deadlock | concurrency |
| `JAVA-POOL-CONNECTION-EXHAUSTION-001` | Mock Database Connection Pool Exhaustion | resource-pool |

All three scenarios are disabled until explicitly started via the REST API, and only one
scenario may be `ACTIVE` per running application process at a time (isolated execution mode).
See `SCENARIO_CATALOG.md` for full details of each scenario.

## Scenario execution walkthrough

The following walks through a complete run of `JAVA-MEM-REFERENCE-LEAK-001` end to end:
trigger, capture, validate, review ground truth, stop, cleanup.

### 1. Trigger

```bash
./scripts/trigger.sh --scenario JAVA-MEM-REFERENCE-LEAK-001
```

```powershell
./scripts/trigger.ps1 -Scenario JAVA-MEM-REFERENCE-LEAK-001
```

This calls `POST /api/v1/scenarios/JAVA-MEM-REFERENCE-LEAK-001/start`, which fails with `403` if
`ENABLE_IFE_SIMULATION` is not `true`, or `409` if another scenario is already `ACTIVE`. On
success it returns:

```json
{
  "runId": "RUN-20260808-113000-0001",
  "scenarioId": "JAVA-MEM-REFERENCE-LEAK-001",
  "correlationId": "CORR-RUN-20260808-113000-0001",
  "status": "ACTIVE",
  "runDirectory": "generated-runs/RUN-20260808-113000-0001"
}
```

The script prints and saves the run ID to `./.last-run-id`. The scenario's static
`ReferenceLeakRegistry` now begins accumulating `IfeLeakMarker`-wrapped
`SimulatedCustomerPayload` objects on `ife-worker-refleak-<n>` worker threads, and nothing
removes them — live heap grows for as long as the scenario stays active, up to the 300-second
auto-stop watchdog.

### 2. Capture

```bash
./scripts/capture.sh --run-id RUN-20260808-113000-0001 --artifacts logs,memory,execution_state
```

```powershell
./scripts/capture.ps1 -RunId RUN-20260808-113000-0001 -Artifacts logs,memory,execution_state
```

This calls `POST /api/v1/scenarios/JAVA-MEM-REFERENCE-LEAK-001/capture` with the requested
artifact types, sizes, and `mode: "both"`, which runs the native diagnostic collectors
(`HotSpotDiagnosticMXBean.dumpHeap` for the heap dump, `ThreadMXBean.dumpAllThreads` for the
thread dump, and the structured log writer) and writes manifest, ground-truth, and report files
under the run directory. The script then invokes
`scripts/generate_synthetic_artifacts.py` to produce the exact-size synthetic counterparts for
the same run and merges both sets of entries into `manifests/artifact-manifest.json`.

### 3. Validate

```bash
./scripts/validate.sh --run-id RUN-20260808-113000-0001
```

```powershell
./scripts/validate.ps1 -RunId RUN-20260808-113000-0001
```

This calls `POST /api/v1/runs/RUN-20260808-113000-0001/validate`, which re-checks every artifact
file on disk against the manifest (existence, size, checksum) and writes
`reports/validation-report.json` in the run directory.

### 4. Review ground truth

Open `generated-runs/RUN-20260808-113000-0001/ground-truth/expected-findings.json`. For this
scenario it documents the expected root cause (unbounded retention in
`ReferenceLeakRegistry`), the expected log event id (`IFE_SCENARIO_JAVA_REFERENCE_LEAK_001`),
the expected worker thread name pattern (`ife-worker-refleak-<n>`), and the source location
(`com.ife.simulator.scenarios.memory.ReferenceLeakScenario`,
`com.ife.simulator.scenarios.memory.ReferenceLeakRegistry`).

### 5. Stop

```bash
./scripts/stop.sh --run-id RUN-20260808-113000-0001
```

```powershell
./scripts/stop.ps1 -RunId RUN-20260808-113000-0001
```

This calls `POST /api/v1/scenarios/JAVA-MEM-REFERENCE-LEAK-001/stop` with the run ID, which
stops the scenario and releases any locks, threads, or pool connections it was holding. Pass
`--kill-process` (bash) / `-KillProcess` (PowerShell) to also kill the application process using
the PID file written by `scripts/start`.

### 6. Cleanup

```bash
./scripts/cleanup.sh --run-id RUN-20260808-113000-0001
```

```powershell
./scripts/cleanup.ps1 -RunId RUN-20260808-113000-0001
```

By default this clears only runtime temp scratch for the run. Pass `--purge` (bash) / `-Purge`
(PowerShell) to delete the entire run directory — this is destructive and irreversible, and the
script warns before doing so.

## Artifact and size configuration

Every artifact request is checked against three limits, from most to least strict for a given
run:

1. **Requested size** — what you ask for. In this job's configuration, logs, memory (heap dump),
   and execution_state (thread dump) are each requested at 500MB.
2. **Job operational ceiling (`hard_max_per_artifact: 1GB`)** — the configured, stricter limit
   for this job. Any single artifact request above 1GB is rejected at preflight, before any
   capture work starts. A 500MB request is comfortably within this ceiling.
3. **System-wide immutable hard ceiling (2GB)** — an absolute limit on any single artifact that
   cannot be overridden by job configuration, CLI flags, or REST request bodies. A request above
   2GB is always rejected regardless of job configuration, even if a job's own ceiling were
   raised above 1GB.

In addition, `max_total_planned_output: 3GB` applies per run (i.e., per scenario invocation,
consistent with the isolated execution model where only one scenario is active at a time) — the
planned output for a single run's requested artifacts is checked against this 3GB figure, not
against a sum across multiple scenarios. A `minimum_free_disk_reserve` of 5GB must remain on disk
after the estimated output of a run, or the run is rejected at preflight.

Only the memory (heap dump) artifact undergoes real size calibration toward its target, using
allocation batches combined with `HotSpotDiagnosticMXBean.dumpHeap`, with a ±10% tolerance. If
the resulting `.hprof` falls outside that tolerance, the manifest honestly records
`PARTIAL_SIZE_MATCH` rather than silently reporting success — this is expected for large targets
because heap-dump byte size is not a linear function of live-heap size. Native logs and native
execution-state (thread dump) artifacts are captured as-captured — whatever size the scenario
naturally produces while running — and are never padded or resized to match the requested size,
because doing so would modify a native artifact after capture. The exact requested size for
logs and execution_state is instead fulfilled only by the synthetic size-stress artifact
generated by `scripts/generate_synthetic_artifacts.py` for the same run.

## Validation

`POST /api/v1/runs/{runId}/validate` (or `scripts/validate`) re-validates every artifact file
recorded in `manifests/artifact-manifest.json` against what is actually on disk — file
existence, byte size, and SHA-256 checksum — and writes the results to
`reports/validation-report.json` in the run directory. Run this after capture and before feeding
artifacts to IFE v1.0, to confirm nothing was truncated, moved, or corrupted between generation
and ingestion.

## Cleanup

`scripts/cleanup` (or manual deletion) removes generated data for a run:

- Without `-Purge`: clears only the run's runtime temp scratch directory (`runtime/` working
  files), leaving artifacts, manifests, ground truth, and reports intact.
- With `-Purge`: deletes the entire `generated-runs/<run-id>/` directory, including all
  artifacts, manifests, ground truth, and reports. This is destructive and cannot be undone —
  the script prints a warning before proceeding.

`/api/v1/scenarios/reset` is a separate kill switch (see Safety Warning) that force-stops any
active run; it does not delete files.

## Troubleshooting

**App won't start / scenarios return 403.**
Confirm `ENABLE_IFE_SIMULATION=true` is set in the process environment that launched the app
(not just in your shell — `scripts/start` sets it for the child process it spawns). `/health`
will still report `UP` even when this flag is unset; only scenario start is blocked.

**App exits immediately at startup with a non-zero exit code.**
Check `IFE_ENVIRONMENT_NAME`. If it contains `production`, `prod`, `customer`, or `live`
(case-insensitive) anywhere in the value, the application deliberately refuses to start. Set it
to `local` or another non-matching value for test environments.

**Port 8080 already in use.**
The application binds to `127.0.0.1:8080` by default. Override it with the `SERVER_PORT`
environment variable, or pass `--port <port>` (bash) / `-Port <port>` (PowerShell) to
`scripts/start`, which sets `SERVER_PORT` for the spawned process and polls the matching health
URL automatically.

**Heap dump calibration is taking a long time, or the manifest reports `PARTIAL_SIZE_MATCH`.**
Calibrating a native `.hprof` toward a 500MB target is an iterative, allocation-and-check
process, and JVM heap-dump byte size does not map linearly to live-heap byte size — near the
1GB/500MB scale this can take noticeably longer than smaller targets, and landing outside the
±10% tolerance is expected occasionally, not a failure. `PARTIAL_SIZE_MATCH` is a valid, honest
status in the manifest and ground truth, not an error condition.

**`python` not found when running `scripts/capture` or `generate_synthetic_artifacts.py`.**
The synthetic artifact generator requires Python 3.9+ on `PATH` (as `python3` on Linux/macOS or
`python` on Windows, depending on your installation). Install Python or adjust `PATH`, then
re-run `scripts/capture`.

## Safety warning

This application is a forensic simulator that deliberately leaks memory, deadlocks threads, and
exhausts a connection pool inside its own process, consuming CPU, memory, and threads up to its
configured limits. It must never be run against, or deployed into, a production environment, and
it is not a service to expose beyond local, authorized testing. It binds to `127.0.0.1` only,
refuses to start under a production-like `IFE_ENVIRONMENT_NAME`, and requires explicit opt-in via
`ENABLE_IFE_SIMULATION`. See `SECURITY_AND_SAFETY.md` for the full safety model.

## Feeding artifacts into IFE v1.0

After a run has been captured and validated, feed its outputs into IFE v1.0 for comparison:

1. Locate the run directory: `generated-runs/<run-id>/`.
2. Take the native artifacts you want IFE v1.0 to analyze from
   `artifacts/native/{logs,memory,execution-state}/` (and, if you want to test IFE v1.0's
   handling of large inputs specifically, the synthetic equivalents from
   `artifacts/synthetic-size-stress/{logs,memory,execution-state}/`).
3. Upload those artifact files to IFE v1.0 as you would any incident's artifacts (logs, heap
   dump, thread dump), and let IFE v1.0 run its normal analysis pipeline against them.
4. Once IFE v1.0 produces its root-cause and recommendation output, open
   `generated-runs/<run-id>/ground-truth/expected-findings.json` from this project and compare
   IFE v1.0's findings against it field by field: does IFE v1.0 identify the correct category,
   the correct scenario signature (log event id, marker/exception names, thread name pattern,
   source location), and a root cause consistent with the ground truth.
5. Record any discrepancies as IFE v1.0 defects or gaps — this project only supplies the known-
   correct answer key, it does not itself judge IFE v1.0's output.

## Final execution checklist

- [ ] Install the required runtime (JDK 21+, Python 3.9+ for synthetic artifact generation)
- [ ] Review the effective configuration (job ceilings, runtime limits, random seed)
- [ ] Select artifact types and sizes for the run (logs, memory, execution_state — 500MB each)
- [ ] Confirm each requested size is at or below the job's `hard_max_per_artifact` ceiling (1GB)
      and the system-wide immutable ceiling (2GB)
- [ ] Review the preflight matrix (per-artifact ceiling, per-run total output, free disk reserve)
- [ ] Set `ENABLE_IFE_SIMULATION=true` (and a non-production `IFE_ENVIRONMENT_NAME`)
- [ ] Build the project (`./mvnw clean package` / `mvnw.cmd clean package`)
- [ ] Start the application (`scripts/start`)
- [ ] List available scenarios (`GET /api/v1/scenarios`)
- [ ] Run one isolated scenario (`scripts/trigger`)
- [ ] Capture native artifacts (`scripts/capture`, native mode)
- [ ] Generate synthetic size-stress artifacts (`scripts/capture` invokes
      `generate_synthetic_artifacts.py` automatically)
- [ ] Validate the run's artifacts against the manifest (`scripts/validate`)
- [ ] Review `ground-truth/expected-findings.json`
- [ ] Submit the artifacts to IFE v1.0 for analysis
- [ ] Compare IFE v1.0's findings against the ground truth
- [ ] Stop the scenario (`scripts/stop`)
- [ ] Clean up the run (`scripts/cleanup`, with `-Purge` if a full delete is intended)
