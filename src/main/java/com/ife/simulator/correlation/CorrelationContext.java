package com.ife.simulator.correlation;

/**
 * Immutable set of correlation identifiers propagated through logs, thread names,
 * exceptions, manifests, and ground-truth files for a single scenario run.
 */
public record CorrelationContext(
        String runId,
        String scenarioId,
        String correlationId,
        long processId,
        long randomSeed
) {
}
