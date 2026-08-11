package com.ife.simulator.scenarios.memory;

/**
 * Wraps a {@link SimulatedCustomerPayload} inside the leaking static registry. The class
 * name "IfeLeakMarker" is the primary correlation marker for JAVA-MEM-REFERENCE-LEAK-001 and
 * is expected to be visible in the resulting heap dump's class histogram / dominator tree.
 */
public final class IfeLeakMarker {

    private final SimulatedCustomerPayload payload;
    private final String scenarioId;
    private final String runId;

    public IfeLeakMarker(SimulatedCustomerPayload payload, String scenarioId, String runId) {
        this.payload = payload;
        this.scenarioId = scenarioId;
        this.runId = runId;
    }

    public SimulatedCustomerPayload payload() {
        return payload;
    }

    public String scenarioId() {
        return scenarioId;
    }

    public String runId() {
        return runId;
    }
}
