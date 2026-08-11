package com.ife.simulator.domain;

import com.ife.simulator.correlation.CorrelationContext;

/**
 * Contract every scenario implementation fulfills. Exactly one scenario may be
 * {@link #isActive()} at a time per running application instance (isolated execution mode).
 */
public interface Scenario {

    String scenarioId();

    /** Starts the deterministic workload that drives this scenario's failure condition. */
    void activate(CorrelationContext ctx);

    /** Stops the workload and releases any held resources (threads, locks, pool connections). */
    void stop();

    boolean isActive();
}
