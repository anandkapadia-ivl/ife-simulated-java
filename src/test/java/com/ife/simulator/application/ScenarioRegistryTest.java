package com.ife.simulator.application;

import com.ife.simulator.domain.ScenarioDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@TestPropertySource(properties = {"ife.simulation.enabled=false", "ife.simulation.environment-name=test"})
class ScenarioRegistryTest {

    private static final Set<String> EXPECTED_SCENARIO_IDS = Set.of(
            "JAVA-MEM-REFERENCE-LEAK-001",
            "JAVA-CONC-THREAD-DEADLOCK-001",
            "JAVA-POOL-CONNECTION-EXHAUSTION-001"
    );

    @Autowired
    private ScenarioRegistry scenarioRegistry;

    @Test
    void catalogContainsExactlyTheThreeExpectedScenarios() {
        List<ScenarioDefinition> all = scenarioRegistry.listAll();
        Set<String> ids = all.stream().map(ScenarioDefinition::scenarioId).collect(Collectors.toSet());
        assertEquals(EXPECTED_SCENARIO_IDS, ids);
    }

    @Test
    void everyScenarioIdIsUnique() {
        List<ScenarioDefinition> all = scenarioRegistry.listAll();
        Set<String> ids = all.stream().map(ScenarioDefinition::scenarioId).collect(Collectors.toSet());
        assertEquals(all.size(), ids.size(), "duplicate scenario_id detected in catalog");
    }

    @Test
    void everyScenarioHasPositiveSafetyLimits() {
        for (ScenarioDefinition definition : scenarioRegistry.listAll()) {
            assertTrue(definition.safety().maxDurationSeconds() > 0,
                    definition.scenarioId() + " must declare a positive max_duration_seconds");
            assertTrue(definition.safety().maxThreadsOrWorkers() > 0,
                    definition.scenarioId() + " must declare a positive max_threads_or_workers");
        }
    }

    @Test
    void everyScenarioIsEnabledByDefault() {
        for (ScenarioDefinition definition : scenarioRegistry.listAll()) {
            assertTrue(definition.enabled(), definition.scenarioId() + " is expected to be enabled in the catalog");
        }
    }

    @Test
    void unknownScenarioIdIsRejected() {
        assertThrows(ScenarioRegistry.UnknownScenarioException.class,
                () -> scenarioRegistry.getDefinition("NOT-A-REAL-SCENARIO"));
        assertThrows(ScenarioRegistry.UnknownScenarioException.class,
                () -> scenarioRegistry.getHandle("NOT-A-REAL-SCENARIO"));
    }

    @Test
    void everyScenarioHasAtLeastOneExpectedSourceLocation() {
        for (ScenarioDefinition definition : scenarioRegistry.listAll()) {
            assertTrue(!definition.expectedSourceLocations().isEmpty(),
                    definition.scenarioId() + " must declare at least one expected source location");
        }
    }
}
