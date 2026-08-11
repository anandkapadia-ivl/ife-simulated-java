package com.ife.simulator.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ife.limits")
public record SimulatorLimitsProperties(
        long hardCeilingBytes,
        long operationalCeilingBytes,
        long maxTotalPlannedOutputBytes,
        long minimumFreeDiskReserveBytes,
        long maxProcessMemoryBytes,
        long maxDiskUsageBytes,
        int maxScenarioDurationSeconds,
        int maxThreadsOrWorkers
) {
}
