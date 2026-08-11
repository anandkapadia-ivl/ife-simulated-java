# Summary

## Ecosystem

Java 21 (JVM), Spring Boot 3.3.4, Maven, built via the included Maven Wrapper (`./mvnw` on
Linux/macOS/Git Bash, `mvnw.cmd` on Windows cmd/PowerShell). No system-wide Maven installation is
required. The synthetic artifact generator (`scripts/generate_synthetic_artifacts.py`) is a
standalone, ecosystem-neutral Python 3 script with no external pip dependencies.

## Scenarios

Exactly three scenarios are implemented, each mutually isolated -- only one may be `ACTIVE` per
running application process at a time:

1. `JAVA-MEM-REFERENCE-LEAK-001` -- Static Reference Leak (Unbounded Registry Retention)
   (category: memory-retention)
2. `JAVA-CONC-THREAD-DEADLOCK-001` -- Two-Lock Thread Deadlock (category: concurrency)
3. `JAVA-POOL-CONNECTION-EXHAUSTION-001` -- Mock Database Connection Pool Exhaustion
   (category: resource-pool)

All three are disabled by default and require an explicit
`POST /api/v1/scenarios/{id}/start` call, which itself requires
`ENABLE_IFE_SIMULATION=true`. Full mechanics, markers, and expected symptoms for each scenario
are documented in `SCENARIO_CATALOG.md`.

## Artifact formats

| Artifact type | Native format | Synthetic format |
|---|---|---|
| memory (heap dump) | `.hprof` (binary HPROF, via `HotSpotDiagnosticMXBean.dumpHeap`) | `.hprof`, filename contains `_synthetic_<size>` |
| execution_state (thread dump) | `.jstack` (text, via `ThreadMXBean.dumpAllThreads`) | `.jstack`, filename contains `_synthetic_<size>` |
| logs | `.log` (UTF-8 JSON Lines, one JSON object per line) | `.log`, filename contains `_synthetic_<size>` |

Synthetic artifacts share the native file extension but are exact-byte-size, are clearly labeled
as synthetic both in the filename and in an in-file content header, and are not valid native
dumps -- they exist to test IFE v1.0's ingestion, chunking, storage, and timeout handling at
scale, not to represent a real JVM state.

## Requested sizes for this job

Logs, memory, and execution_state are each requested at 500MB per run. Both native and synthetic
artifacts are generated for every requested artifact type/size (`artifact_generation_mode:
both`): the native artifact is genuinely captured from the running JVM (as-captured for logs and
execution_state; calibrated toward the target for memory), and the synthetic artifact is
generated separately at the exact requested byte size.

## Ceiling relationship

Three limits apply, from loosest to strictest, to any single artifact:

- System-wide immutable hard ceiling: 2GB. Cannot be overridden by any configuration, CLI
  argument, or REST request body.
- This job's configured operational ceiling (hard_max_per_artifact): 1GB. Stricter than the
  system ceiling, and specific to this job's configuration; any single artifact request above
  1GB is rejected at preflight.
- Requested size for this job: 500MB per artifact (logs, memory, execution_state) -- within both
  ceilings.

max_total_planned_output: 3GB is checked per run (per scenario invocation), not summed across the
three scenarios, consistent with the isolated execution model where only one scenario runs at a
time. minimum_free_disk_reserve: 5GB must remain free after a run's estimated output, or the run
is rejected at preflight.

## Validation approach

After capture, POST /api/v1/runs/{runId}/validate (or scripts/validate) re-checks every artifact
file recorded in the run's manifests/artifact-manifest.json against what is actually on disk --
existence, byte size, and SHA-256 checksum -- and writes the outcome to
reports/validation-report.json. This closes the loop between what the manifest claims was
produced and what is actually present before the artifacts are handed to IFE v1.0.

## Structure overview

The repository root contains pom.xml (Spring Boot 3.3.4 / Java 21 Maven build) and the Maven
Wrapper (mvnw, mvnw.cmd). Application source lives under src/main/java, organized by package:
com.ife.simulator.scenarios.memory (ReferenceLeakScenario, ReferenceLeakRegistry),
com.ife.simulator.scenarios.concurrency (ThreadDeadlockScenario, DeadlockCoordinator),
com.ife.simulator.scenarios.pools (ConnectionExhaustionScenario), and
com.ife.simulator.infrastructure.mocks (MockConnectionPool). src/main/resources holds application
and logging configuration; src/test/java holds unit and integration tests, with the heavy
calibration tests tagged so the default mvnw test run excludes them. The config directory holds
scenario definitions, workload profiles, and logging configuration; artifact-templates holds
templates for execution-state, logs, and memory-metadata. scripts contains the build, start,
trigger, capture, validate, stop, and cleanup scripts (each provided as .sh and .ps1) plus
generate_synthetic_artifacts.py. generated-runs holds per-run output directories, laid out as
described in ARCHITECTURE.md.

## Known limitations

Native heap dump size targeting is best-effort (PARTIAL_SIZE_MATCH is expected, not an error);
native logs and native execution-state artifacts are as-captured, not size-targeted, by design;
the IFE v1.0 parser names in ife-compatibility-profile.yaml are placeholders; the app requires
the HotSpot com.sun.management MXBean; heavy calibration tests are excluded from the default test
run; and isolated execution is enforced at the application level rather than via a new OS process
per scenario trigger. Full detail and rationale for each is in ASSUMPTIONS.md.
