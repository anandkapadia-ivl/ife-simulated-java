package com.ife.simulator.scenarios.memory;

import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ReferenceLeakScenarioTest {

    private final ReferenceLeakRegistry registry = new ReferenceLeakRegistry();
    private final ReferenceLeakScenario scenario = new ReferenceLeakScenario(registry, mock(CorrelationLogger.class));

    @AfterEach
    void tearDown() {
        scenario.stop();
        registry.clear();
    }

    @Test
    void activateGrowsTheStaticRegistryAndStopReleasesWorkers() throws InterruptedException {
        CorrelationContext ctx = new CorrelationContext("RUN-TEST-REFLEAK", ReferenceLeakScenario.SCENARIO_ID,
                "CORR-RUN-TEST-REFLEAK", 1L, 42L);

        assertFalse(scenario.isActive());
        scenario.activate(ctx);
        assertTrue(scenario.isActive());

        waitUntilRegistryGrows();
        int sizeWhileActive = registry.size();
        assertTrue(sizeWhileActive > 0, "registry should have accumulated at least one retained entry");
        assertTrue(registry.retainedBytesEstimate() > 0, "retained bytes estimate should be positive while active");

        scenario.stop();
        assertFalse(scenario.isActive());

        // Stopping halts new growth but does NOT clear already-retained entries (that is the leak).
        int sizeAfterStop = registry.size();
        assertTrue(sizeAfterStop >= sizeWhileActive);
    }

    private void waitUntilRegistryGrows() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (registry.size() == 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
    }
}
