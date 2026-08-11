package com.ife.simulator.domain;

/** Runtime safety guardrails enforced for every scenario run. */
public record SafetyLimits(
        int maxDurationSeconds,
        long maxMemoryBytes,
        int maxThreadsOrWorkers,
        boolean autoStop
) {
}
