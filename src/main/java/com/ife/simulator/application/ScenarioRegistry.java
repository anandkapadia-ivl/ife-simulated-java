package com.ife.simulator.application;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.ife.simulator.domain.Scenario;
import com.ife.simulator.domain.ScenarioCatalogYaml;
import com.ife.simulator.domain.ScenarioDefinition;
import com.ife.simulator.domain.SafetyLimits;
import com.ife.simulator.domain.SourceLocation;
import com.ife.simulator.domain.ScenarioCategory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loads the static scenario catalog (classpath {@code scenario-catalog.yaml}) and maps each
 * catalog entry to its executable {@link Scenario} bean by scenario ID.
 */
@Component
public class ScenarioRegistry {

    private final Map<String, ScenarioDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, Scenario> handles = new LinkedHashMap<>();

    public ScenarioRegistry(List<Scenario> scenarioBeans) {
        for (Scenario bean : scenarioBeans) {
            handles.put(bean.scenarioId(), bean);
        }
        loadCatalog();
        validateEveryBeanIsCataloged();
    }

    private void loadCatalog() {
        ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory())
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        try (InputStream in = new ClassPathResource("scenario-catalog.yaml").getInputStream()) {
            ScenarioCatalogYaml.Root root = yamlMapper.readValue(in, ScenarioCatalogYaml.Root.class);
            for (ScenarioCatalogYaml.Entry entry : root.scenarios()) {
                definitions.put(entry.scenarioId(), toDomain(entry));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load scenario-catalog.yaml from classpath", e);
        }
    }

    private void validateEveryBeanIsCataloged() {
        for (String scenarioId : handles.keySet()) {
            if (!definitions.containsKey(scenarioId)) {
                throw new IllegalStateException(
                        "Scenario bean '" + scenarioId + "' has no matching entry in scenario-catalog.yaml");
            }
        }
    }

    private ScenarioDefinition toDomain(ScenarioCatalogYaml.Entry entry) {
        List<SourceLocation> sourceLocations = entry.expectedBehavior().expectedSourceLocations().stream()
                .map(s -> new SourceLocation(s.file(), s.classOrModule(), s.methodOrFunction(), s.lineRange()))
                .toList();
        return new ScenarioDefinition(
                entry.scenarioId(),
                entry.name(),
                ScenarioCategory.valueOf(entry.category().toUpperCase(Locale.ROOT).replace('-', '_')),
                entry.ecosystem(),
                entry.enabled(),
                entry.executionMode(),
                entry.riskLevel(),
                entry.description(),
                entry.trigger(),
                new SafetyLimits(entry.safety().maxDurationSeconds(), entry.safety().maxMemoryBytes(),
                        entry.safety().maxThreadsOrWorkers(), entry.safety().autoStop()),
                entry.expectedBehavior().expectedLogEventIds().isEmpty() ? null
                        : entry.expectedBehavior().expectedLogEventIds().get(0),
                entry.expectedBehavior().retainedTypeNames(),
                entry.expectedBehavior().expectedThreadNamePatterns(),
                sourceLocations
        );
    }

    public List<ScenarioDefinition> listAll() {
        return List.copyOf(definitions.values());
    }

    public ScenarioDefinition getDefinition(String scenarioId) {
        ScenarioDefinition definition = definitions.get(scenarioId);
        if (definition == null) {
            throw new UnknownScenarioException(scenarioId);
        }
        return definition;
    }

    public Scenario getHandle(String scenarioId) {
        Scenario handle = handles.get(scenarioId);
        if (handle == null) {
            throw new UnknownScenarioException(scenarioId);
        }
        return handle;
    }

    public static final class UnknownScenarioException extends RuntimeException {
        public UnknownScenarioException(String scenarioId) {
            super("UNKNOWN_SCENARIO: no scenario registered with ID '" + scenarioId + "'");
        }
    }
}
