package com.ife.simulator.domain;

import java.util.List;
import java.util.Map;

/**
 * DTOs mirroring the on-disk {@code scenario-catalog.yaml} shape (section 10 of the master
 * prompt). Parsed with a snake_case-configured YAML {@code ObjectMapper}, so these camelCase
 * record component names map directly onto the snake_case YAML keys without needing
 * per-field {@code @JsonProperty} annotations.
 */
public final class ScenarioCatalogYaml {

    private ScenarioCatalogYaml() {
    }

    public record Root(List<Entry> scenarios) {
    }

    public record Entry(
            String scenarioId,
            String name,
            String category,
            String ecosystem,
            boolean enabled,
            String executionMode,
            String riskLevel,
            String description,
            Map<String, Object> trigger,
            Safety safety,
            ExpectedBehavior expectedBehavior
    ) {
    }

    public record Safety(
            int maxDurationSeconds,
            long maxMemoryBytes,
            int maxThreadsOrWorkers,
            boolean autoStop
    ) {
    }

    public record ExpectedBehavior(
            List<String> retainedTypeNames,
            List<String> expectedThreadNamePatterns,
            List<String> expectedLogEventIds,
            List<SourceLocationEntry> expectedSourceLocations
    ) {
    }

    public record SourceLocationEntry(
            String file,
            String classOrModule,
            String methodOrFunction,
            String lineRange
    ) {
    }
}
