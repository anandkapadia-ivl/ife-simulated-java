package com.ife.simulator.application;

import com.ife.simulator.common.RunDirectoryManager;
import com.ife.simulator.configuration.SimulationFlags;
import com.ife.simulator.configuration.SimulatorLimitsProperties;
import com.ife.simulator.correlation.CorrelationLogger;
import com.ife.simulator.correlation.GroundTruthWriter;
import com.ife.simulator.correlation.ManifestWriter;
import com.ife.simulator.correlation.RunIdentifiers;
import com.ife.simulator.domain.RunState;
import com.ife.simulator.domain.SafetyLimits;
import com.ife.simulator.domain.Scenario;
import com.ife.simulator.domain.ScenarioCategory;
import com.ife.simulator.domain.ScenarioDefinition;
import com.ife.simulator.domain.ScenarioStatus;
import com.ife.simulator.infrastructure.diagnostics.ArtifactValidator;
import com.ife.simulator.infrastructure.diagnostics.HeapDumpCollector;
import com.ife.simulator.infrastructure.diagnostics.LogNativeFinalizer;
import com.ife.simulator.infrastructure.diagnostics.ThreadDumpCollector;
import com.ife.simulator.scenarios.memory.ReferenceLeakRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScenarioOrchestrationServiceTest {

    @Mock private ScenarioRegistry scenarioRegistry;
    @Mock private RunDirectoryManager runDirectoryManager;
    @Mock private CorrelationLogger correlationLogger;
    @Mock private GroundTruthWriter groundTruthWriter;
    @Mock private ManifestWriter manifestWriter;
    @Mock private HeapDumpCollector heapDumpCollector;
    @Mock private ThreadDumpCollector threadDumpCollector;
    @Mock private LogNativeFinalizer logNativeFinalizer;
    @Mock private ArtifactValidator artifactValidator;
    @Mock private ReferenceLeakRegistry referenceLeakRegistry;
    @Mock private Scenario scenarioHandle;

    @TempDir
    Path tempDir;

    private static final SimulatorLimitsProperties LIMITS = new SimulatorLimitsProperties(
            2147483648L, 1073741824L, 3221225472L, 5368709120L, 3221225472L, 53687091200L, 300, 300);

    private ScenarioOrchestrationService serviceWith(SimulationFlags flags) {
        RunIdentifiers runIdentifiers = new RunIdentifiers();
        return new ScenarioOrchestrationService(scenarioRegistry, runIdentifiers, runDirectoryManager,
                correlationLogger, groundTruthWriter, manifestWriter, heapDumpCollector, threadDumpCollector,
                logNativeFinalizer, artifactValidator, referenceLeakRegistry, flags, LIMITS);
    }

    @BeforeEach
    void stubRunDirectories() {
        lenient().when(runDirectoryManager.createRunDirectory(anyString())).thenReturn(tempDir.resolve("run"));
        lenient().when(runDirectoryManager.configDir(anyString())).thenReturn(tempDir.resolve("run/config"));
        lenient().when(runDirectoryManager.runtimeDir(anyString())).thenReturn(tempDir.resolve("run/runtime"));
        lenient().when(runDirectoryManager.reportsDir(anyString())).thenReturn(tempDir.resolve("run/reports"));
    }

    private ScenarioDefinition definition(String id, boolean enabled) {
        return new ScenarioDefinition(id, "Test Scenario", ScenarioCategory.CONCURRENCY, "java", enabled,
                "isolated", "low", "desc", Map.of(), new SafetyLimits(60, 1000L, 1, false),
                "EVT_TEST", List.of(), List.of(), List.of());
    }

    @Test
    void startThrowsWhenSimulationDisabled() {
        ScenarioOrchestrationService service = serviceWith(new SimulationFlags(false, "test", 1L));
        assertThrows(OrchestrationExceptions.SimulationDisabledException.class,
                () -> service.start("JAVA-CONC-THREAD-DEADLOCK-001"));
    }

    @Test
    void startThrowsWhenScenarioDisabledInCatalog() {
        ScenarioOrchestrationService service = serviceWith(new SimulationFlags(true, "test", 1L));
        when(scenarioRegistry.getDefinition("X")).thenReturn(definition("X", false));
        assertThrows(OrchestrationExceptions.ScenarioDisabledException.class, () -> service.start("X"));
    }

    @Test
    void startSucceedsThenRejectsASecondConcurrentScenario() {
        ScenarioOrchestrationService service = serviceWith(new SimulationFlags(true, "test", 1L));
        when(scenarioRegistry.getDefinition("Y")).thenReturn(definition("Y", true));
        when(scenarioRegistry.getHandle("Y")).thenReturn(scenarioHandle);

        RunState runState = service.start("Y");
        assertEquals(ScenarioStatus.ACTIVE, runState.status());
        assertEquals("Y", runState.correlation().scenarioId());

        assertThrows(OrchestrationExceptions.ScenarioAlreadyActiveException.class, () -> service.start("Y"));
    }

    @Test
    void stopReleasesTheActiveSlotForANewScenario() {
        ScenarioOrchestrationService service = serviceWith(new SimulationFlags(true, "test", 1L));
        when(scenarioRegistry.getDefinition("Y")).thenReturn(definition("Y", true));
        when(scenarioRegistry.getHandle("Y")).thenReturn(scenarioHandle);

        RunState runState = service.start("Y");
        service.stop("Y", runState.correlation().runId());
        assertEquals(ScenarioStatus.STOPPED, runState.status());

        // Isolated mode: once stopped, a new run of the same scenario is allowed again.
        RunState secondRun = service.start("Y");
        assertEquals(ScenarioStatus.ACTIVE, secondRun.status());
    }

    @Test
    void unknownRunIdIsRejectedForStatusStopCaptureAndValidate() {
        ScenarioOrchestrationService service = serviceWith(new SimulationFlags(true, "test", 1L));
        assertThrows(OrchestrationExceptions.UnknownRunException.class, () -> service.status("NOPE"));
        assertThrows(OrchestrationExceptions.UnknownRunException.class, () -> service.stop("ANY", "NOPE"));
        assertThrows(OrchestrationExceptions.UnknownRunException.class, () -> service.artifacts("NOPE"));
    }

    @Test
    void stoppingWithTheWrongScenarioIdIsRejected() {
        ScenarioOrchestrationService service = serviceWith(new SimulationFlags(true, "test", 1L));
        when(scenarioRegistry.getDefinition("Y")).thenReturn(definition("Y", true));
        when(scenarioRegistry.getHandle("Y")).thenReturn(scenarioHandle);

        RunState runState = service.start("Y");
        assertThrows(OrchestrationExceptions.RunScenarioMismatchException.class,
                () -> service.stop("SOME-OTHER-SCENARIO", runState.correlation().runId()));
    }
}
