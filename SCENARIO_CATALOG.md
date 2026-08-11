# Scenario Catalog

This catalog documents the three scenarios implemented by this project. Scenario IDs, category
names, marker names, exception names, thread name patterns, and source locations below are exact
and must be treated as authoritative when correlating captured artifacts, logs, and ground truth
back to a specific scenario.

All three scenarios are disabled by default and only become active via
`POST /api/v1/scenarios/{scenarioId}/start`, which itself requires `ENABLE_IFE_SIMULATION=true`.
They are mutually isolated: this project's `execution_mode` is `isolated`, so only one scenario
may be `ACTIVE` per running application process at a time. Every scenario is implemented using
genuine Java/JVM constructs specific to this ecosystem — nothing here is adapted from another
language's runtime model.

---

## JAVA-MEM-REFERENCE-LEAK-001 — Static Reference Leak (Unbounded Registry Retention)

**Category:** memory-retention

**Description:** A static, application-lifetime registry accumulates objects as workload runs
and nothing ever removes entries from it, so the JVM's live heap grows without bound for as long
as the scenario remains active. This models a common real-world defect: a cache, session table,
or request-tracking map that is never evicted or expired.

**Trigger mechanics:** On activation, worker threads named `ife-worker-refleak-<n>` continuously
generate simulated workload items. Each item is a `SimulatedCustomerPayload` object, wrapped in
an `IfeLeakMarker` wrapper, and inserted into `ReferenceLeakRegistry` — a static
`ConcurrentHashMap` — keyed by a per-request ID. No code path ever removes an entry from this map.
As long as the scenario is active (bounded by the 300-second scenario duration watchdog), the
registry, and therefore live heap usage, grows monotonically.

**Expected symptom:** Steadily increasing live heap occupancy over the scenario's active
duration, with no corresponding decrease after garbage collection, because the objects remain
strongly reachable through the static registry. A heap dump taken while the scenario is active
will show a dominant retained-size path rooted at the static `ReferenceLeakRegistry` map, holding
a large number of `IfeLeakMarker`-wrapped `SimulatedCustomerPayload` instances.

**Expected code location(s):**
- `com.ife.simulator.scenarios.memory.ReferenceLeakScenario` — orchestrates the scenario
  (starts/stops worker threads, drives the workload).
- `com.ife.simulator.scenarios.memory.ReferenceLeakRegistry` — the static leak point (the
  never-cleared `ConcurrentHashMap`).

**Expected artifact indicators:**
- Logs: event id `IFE_SCENARIO_JAVA_REFERENCE_LEAK_001`.
- Execution state (thread dump): threads named `ife-worker-refleak-<n>`.
- Memory (heap dump): dominant retained-size path through the static `ReferenceLeakRegistry`
  field, holding `IfeLeakMarker` / `SimulatedCustomerPayload` instances.

**Safety limit:** Bounded by the shared 300-second (`max_scenario_duration_seconds`) watchdog,
which auto-stops the scenario regardless of how large the registry has grown, and by
`max_process_memory` (3GB) for this job, beyond which the process itself would be constrained by
the JVM/host.

**Ecosystem support note:** Java-specific. Relies on the JVM's strong-reference garbage
collection semantics and a genuine `java.util.concurrent.ConcurrentHashMap` held via a `static`
field — the exact mechanism by which unbounded retention leaks happen in real JVM applications,
not a construct borrowed from another language's memory model.

---

## JAVA-CONC-THREAD-DEADLOCK-001 — Two-Lock Thread Deadlock

**Category:** concurrency

**Description:** Two worker threads each acquire two locks in opposite order, producing a
genuine, detectable JVM-level circular lock-wait — a deadlock, not a simulated or logged
approximation of one.

**Trigger mechanics:** On activation, two named worker threads, `ife-worker-deadlock-A` and
`ife-worker-deadlock-B`, are started. Each thread acquires two `java.util.concurrent.locks.ReentrantLock`
instances, held by named lock holder objects `IfeDeadlockResourceA` and `IfeDeadlockResourceB`, in
opposite order: thread A locks `IfeDeadlockResourceA` then attempts to lock `IfeDeadlockResourceB`;
thread B locks `IfeDeadlockResourceB` then attempts to lock `IfeDeadlockResourceA`. Once both
threads hold their first lock and each blocks waiting for the other's lock, a genuine circular
wait exists at the JVM level. The scenario raises `IfeDeadlockDetectedException` once the deadlock
condition is confirmed.

**Expected symptom:** Both worker threads are permanently blocked (state `BLOCKED`) waiting on
each other's lock for as long as the scenario remains active, up to the 300-second auto-stop
watchdog. A thread dump taken while active will show the classic circular lock-wait pattern that
the JVM itself recognizes and reports in a "Found one Java-level deadlock" style cycle.

**Expected code location(s):**
- `com.ife.simulator.scenarios.concurrency.ThreadDeadlockScenario` — orchestrates the scenario
  (starts the two worker threads, drives them into the lock-order conflict).
- `com.ife.simulator.scenarios.concurrency.DeadlockCoordinator` — coordinates the lock acquisition
  ordering and detects/confirms the deadlock condition.

**Expected artifact indicators:**
- Logs: event id `IFE_SCENARIO_JAVA_THREAD_DEADLOCK_001`.
- Execution state (thread dump): threads named `ife-worker-deadlock-A` and
  `ife-worker-deadlock-B`, each `BLOCKED` on a `ReentrantLock` owned by the other, with lock
  holder identifiers `IfeDeadlockResourceA` and `IfeDeadlockResourceB` visible in the dump, and a
  JVM-detected deadlock cycle in the thread dump text (a "Found one Java-level deadlock" style
  section).
- Exception type `IfeDeadlockDetectedException` recorded once the deadlock condition is
  confirmed.

**Safety limit:** Bounded by the shared 300-second (`max_scenario_duration_seconds`) watchdog,
which force-releases the locks and stops both worker threads regardless of the deadlock's
duration, preventing an indefinitely stuck process.

**Ecosystem support note:** Java-specific. Uses genuine `java.util.concurrent.locks.ReentrantLock`
instances acquired in conflicting order across two real JVM threads — the same mechanism by which
real Java applications deadlock — rather than a cooperative or simulated wait construct from a
different concurrency model.

---

## JAVA-POOL-CONNECTION-EXHAUSTION-001 — Mock Database Connection Pool Exhaustion

**Category:** resource-pool

**Description:** An in-process, fixed-size mock database connection pool has every connection
borrowed and held (modeling a slow-query or connection-leak pattern), while additional callers
queue for a connection and eventually time out waiting. No real database, network connection, or
broker is involved anywhere in this scenario.

**Trigger mechanics:** On activation, `MockConnectionPool` — a fixed-size, purely in-process mock
pool with no real network or database backing — has all of its connections borrowed by holder
threads named `ife-pool-holder-<n>`, which then hold those connections without releasing them
(simulating a slow query or a connection leak). Additional simulated callers subsequently attempt
to borrow a connection from the exhausted pool, queue, and time out. Each timed-out borrow attempt
is marked with `IfePoolStarvationMarker` and raises `IfePoolStarvationException`.

**Expected symptom:** All pool connections shown as borrowed/held with none available; caller
threads blocked in a borrow-wait state and then failing with timeout exceptions once their wait
exceeds the pool's configured timeout. This models the classic "pool exhausted, callers timing
out" resource-starvation pattern seen in real connection-pooled applications.

**Expected code location(s):**
- `com.ife.simulator.scenarios.pools.ConnectionExhaustionScenario` — orchestrates the scenario
  (starts holder threads, drives simulated callers against the exhausted pool).
- `com.ife.simulator.infrastructure.mocks.MockConnectionPool` — the in-process mock connection
  pool implementation (fixed size, no real network/database).

**Expected artifact indicators:**
- Logs: event id `IFE_SCENARIO_JAVA_POOL_EXHAUSTION_001`.
- Execution state (thread dump): holder threads named `ife-pool-holder-<n>`, each shown holding a
  borrowed mock connection; caller threads shown blocked waiting to borrow.
- Marker `IfePoolStarvationMarker` on timed-out borrow attempts; exception type
  `IfePoolStarvationException` raised when a borrow attempt times out.

**Safety limit:** Bounded by the shared 300-second (`max_scenario_duration_seconds`) watchdog,
which releases all held mock connections and stops all holder threads regardless of how many
callers are queued, and by the fixed size of `MockConnectionPool` itself, which bounds how many
connections can ever be borrowed at once.

**Ecosystem support note:** Java-specific. Implemented as a genuine in-process mock pool with
real JVM thread contention over a bounded resource (no real database, network socket, or broker
involved) — the same borrow/hold/timeout mechanics that real Java connection-pool libraries
exhibit under exhaustion, not a construct adapted from another ecosystem's pooling model.
