package com.ife.simulator.scenarios.memory;

import java.time.Instant;

/**
 * Synthetic domain payload retained by {@link ReferenceLeakRegistry}. The class name itself
 * is a correlation marker: it is expected to appear in heap-dump class histograms once the
 * JAVA-MEM-REFERENCE-LEAK-001 scenario has run.
 */
public final class SimulatedCustomerPayload {

    private final String requestId;
    private final String correlationId;
    private final byte[] body;
    private final String createdAt;

    public SimulatedCustomerPayload(String requestId, String correlationId, byte[] body) {
        this.requestId = requestId;
        this.correlationId = correlationId;
        this.body = body;
        this.createdAt = Instant.now().toString();
    }

    public String requestId() {
        return requestId;
    }

    public String correlationId() {
        return correlationId;
    }

    public byte[] body() {
        return body;
    }

    public String createdAt() {
        return createdAt;
    }

    public int sizeBytes() {
        return body.length;
    }
}
