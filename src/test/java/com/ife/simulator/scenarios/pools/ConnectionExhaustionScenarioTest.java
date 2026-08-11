package com.ife.simulator.scenarios.pools;

import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class ConnectionExhaustionScenarioTest {

    private final CorrelationLogger logger = mock(CorrelationLogger.class);
    private final ConnectionExhaustionScenario scenario = new ConnectionExhaustionScenario(logger);

    @AfterEach
    void tearDown() {
        scenario.stop();
    }

    @Test
    void activateExhaustsThePoolAndLogsStarvationWarnings() {
        CorrelationContext ctx = new CorrelationContext("RUN-TEST-POOL", ConnectionExhaustionScenario.SCENARIO_ID,
                "CORR-RUN-TEST-POOL", 1L, 42L);

        scenario.activate(ctx);
        assertTrue(scenario.isActive());

        verify(logger, timeout(5000).atLeastOnce()).log(eq(ctx), eq("WARN"), eq("IFE_SCENARIO_JAVA_POOL_EXHAUSTION_001"),
                anyString(), anyString(), anyString(), anyInt(),
                contains(ConnectionExhaustionScenario.POOL_STARVATION_MARKER), any(Map.class));

        scenario.stop();
        assertFalse(scenario.isActive());
    }
}
