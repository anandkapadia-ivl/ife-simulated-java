package com.ife.simulator.domain;

import java.util.List;
import java.util.Map;

/** Static, catalog-level metadata describing one forensic scenario. Immutable. */
public record ScenarioDefinition(
        String scenarioId,
        String name,
        ScenarioCategory category,
        String ecosystem,
        boolean enabled,
        String executionMode,
        String riskLevel,
        String description,
        Map<String, Object> trigger,
        SafetyLimits safety,
        String expectedLogEventId,
        List<String> expectedRetainedTypeNames,
        List<String> expectedThreadNamePatterns,
        List<SourceLocation> expectedSourceLocations
) {
}
