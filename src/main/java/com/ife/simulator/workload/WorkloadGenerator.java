package com.ife.simulator.workload;

import java.util.Random;

/**
 * Deterministic, seeded workload driver shared by all scenarios. Reusing the same seed
 * (propagated via {@code CorrelationContext.randomSeed()}) makes a given scenario run
 * reproducible in its content shape, even though wall-clock timing still varies.
 */
public class WorkloadGenerator {

    private final Random random;

    public WorkloadGenerator(long seed) {
        this.random = new Random(seed);
    }

    public synchronized byte[] randomPayload(int sizeBytes) {
        byte[] payload = new byte[sizeBytes];
        random.nextBytes(payload);
        return payload;
    }

    public synchronized int nextInt(int bound) {
        return random.nextInt(bound);
    }

    public synchronized long nextLong() {
        return random.nextLong();
    }
}
