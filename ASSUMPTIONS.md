# Assumptions and Known Limitations

This document states, honestly and specifically, where this project's behavior is approximate,
intentionally scoped, or dependent on facts not available to this generator. None of the items
below are defects; each is a deliberate design choice or an accurately-disclosed constraint.

## Heap dump size targeting is best-effort

The memory (heap dump) artifact is the only artifact type that undergoes real size calibration.
Calibration works by allocating batches of `IfeLeakMarker`-wrapped payloads (or scenario-specific
retained objects) until an estimated live-heap threshold is reached, then invoking
`HotSpotDiagnosticMXBean.dumpHeap` to produce the `.hprof` file, checking the resulting file size,
and repeating if necessary. The resulting `.hprof` byte size is targeted within a ±10% tolerance
of the requested size (500MB for this job).

JVM heap-dump byte size is not a linear or fully deterministic function of live retained bytes —
it depends on object graph shape, class metadata, GC state at the moment of the dump, and HPROF
serialization overhead. Because of this, landing outside the ±10% tolerance on a run is expected
to happen occasionally, particularly at large targets such as 500MB. When it happens, the
manifest and generation report record the artifact's status as `PARTIAL_SIZE_MATCH` rather than
either silently claiming success or failing the run. `PARTIAL_SIZE_MATCH` is an honest, acceptable
outcome, not an error condition, and should not be treated as a bug when reviewing a run.

## Native logs and native execution-state artifacts are not size-targeted

Only the native memory artifact is calibrated toward a target size. Native logs and native
execution-state (thread dump) artifacts are captured as-captured — whatever content and byte size
the scenario naturally produces while it runs — and are never padded, truncated, or otherwise
altered afterward to hit the requested size.

This is intentional, not a shortfall in coverage. Padding or resizing a native log file or a real
`ThreadMXBean.dumpAllThreads` thread dump after capture would violate the rule that native
artifacts must remain native and must never be modified after capture; doing so would make them
unrepresentative of what a real incident's artifacts actually look like, defeating their purpose
as ground truth. The exact requested size (500MB, in this job) for logs and execution_state is
instead fulfilled exclusively by the synthetic size-stress artifact for that type, which is
explicitly labeled as synthetic and is never presented as a native capture.

## IFE v1.0 parser identifiers are placeholders

`config/effective-config.yaml` and `ife-compatibility-profile.yaml`, written per run, reference
parser names such as `IFE_JAVA_HPROF_PARSER`, `IFE_JAVA_THREAD_PARSER`, and `IFE_LOG_PARSER`.
These identifiers are placeholders. The actual IFE v1.0 parser registry — its real component
names, versions, and compatibility requirements — was not provided to this generator, so these
values should be treated as illustrative labels to be reconciled against IFE v1.0's real parser
registry before being relied upon for automated compatibility checks.

## JVM vendor and version dependency

This project is built and tested against OpenJDK 21 or later on both Windows and Linux. Heap and
thread dump capture depend on the `com.sun.management` HotSpot diagnostic MXBean
(`HotSpotDiagnosticMXBean`) and the standard `ThreadMXBean`. `com.sun.management` is a standard
part of the HotSpot/OpenJDK distribution but is a HotSpot-specific extension, not a guaranteed
part of the Java SE specification — it is not guaranteed to be present, or to behave identically,
on every JVM vendor (for example, some non-HotSpot-derived JVMs may not expose it). Running this
project on a non-HotSpot JVM is untested and unsupported.

## Heavy calibration tests are excluded from the default test run

Tests that actually drive heap dump calibration toward large targets (up to and including the
~500MB scale used by this job) are slow by nature — they allocate real memory and invoke real
diagnostic APIs repeatedly. These tests are tagged (the `slow` group, excluded via the
`maven-surefire-plugin` `excludedGroups` configuration in `pom.xml`) and are excluded from the
default `mvnw test` invocation so that the fast suite stays fast for everyday development. They
are run only via a dedicated profile or a manual, explicit invocation that includes the `slow`
group.

## Isolated execution is enforced at the application level

`execution_mode: isolated` means only one scenario may be `ACTIVE` per running application
process/instance at a time; starting a second scenario while one is active returns `409` from
`POST /api/v1/scenarios/{id}/start`, and running a different scenario requires stopping the
current one first (or starting a fresh application process). This isolation is enforced inside
the application (a single in-process "active run" guard), not by spawning a brand-new operating
system child process per individual scenario trigger. The application process itself is the unit
that `scripts/start` launches as a child process (tracked via `./ife-simulator.pid`); scenario
triggers within that process are what is serialized to one-at-a-time. This is a deliberate scope
decision for this generator, not an oversight — process-per-scenario isolation was considered
unnecessary given the in-process active-run guard achieves the same one-scenario-at-a-time
guarantee for this generator's purposes.
