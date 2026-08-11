package com.ife.simulator.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.ife.simulator.common.ChecksumUtil;
import com.ife.simulator.common.RunDirectoryManager;
import com.ife.simulator.common.SizeParser;
import com.ife.simulator.configuration.SimulationFlags;
import com.ife.simulator.configuration.SimulatorLimitsProperties;
import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import com.ife.simulator.correlation.GroundTruthWriter;
import com.ife.simulator.correlation.ManifestWriter;
import com.ife.simulator.correlation.RunIdentifiers;
import com.ife.simulator.domain.ArtifactManifestEntry;
import com.ife.simulator.domain.RunState;
import com.ife.simulator.domain.Scenario;
import com.ife.simulator.domain.ScenarioDefinition;
import com.ife.simulator.domain.ScenarioStatus;
import com.ife.simulator.infrastructure.diagnostics.ArtifactValidationResult;
import com.ife.simulator.infrastructure.diagnostics.ArtifactValidator;
import com.ife.simulator.infrastructure.diagnostics.HeapDumpCollector;
import com.ife.simulator.infrastructure.diagnostics.LogNativeFinalizer;
import com.ife.simulator.infrastructure.diagnostics.NativeCaptureResult;
import com.ife.simulator.infrastructure.diagnostics.ThreadDumpCollector;
import com.ife.simulator.scenarios.memory.ReferenceLeakRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Coordinates the scenario lifecycle end to end: activation, native artifact capture,
 * manifest/ground-truth generation, validation, stop, and the kill switch. Enforces isolated
 * execution mode (exactly one ACTIVE scenario per running instance) and the safety duration
 * watchdog.
 */
@Service
public class ScenarioOrchestrationService {

    private static final double MEMORY_SIZE_TOLERANCE_PERCENT = 10.0;

    private final ScenarioRegistry scenarioRegistry;
    private final RunIdentifiers runIdentifiers;
    private final RunDirectoryManager runDirectoryManager;
    private final CorrelationLogger correlationLogger;
    private final GroundTruthWriter groundTruthWriter;
    private final ManifestWriter manifestWriter;
    private final HeapDumpCollector heapDumpCollector;
    private final ThreadDumpCollector threadDumpCollector;
    private final LogNativeFinalizer logNativeFinalizer;
    private final ArtifactValidator artifactValidator;
    private final ReferenceLeakRegistry referenceLeakRegistry;
    private final SimulationFlags simulationFlags;
    private final SimulatorLimitsProperties limits;

    private final Map<String, RunState> runsById = new ConcurrentHashMap<>();
    private final AtomicReference<RunState> activeRun = new AtomicReference<>();
    private final Map<String, ScheduledFuture<?>> watchdogTasks = new ConcurrentHashMap<>();
    private final ScheduledExecutorService watchdogExecutor = Executors.newSingleThreadScheduledExecutor(
            r -> new Thread(r, "ife-safety-watchdog"));
    private final ObjectMapper jsonMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public ScenarioOrchestrationService(ScenarioRegistry scenarioRegistry, RunIdentifiers runIdentifiers,
                                         RunDirectoryManager runDirectoryManager, CorrelationLogger correlationLogger,
                                         GroundTruthWriter groundTruthWriter, ManifestWriter manifestWriter,
                                         HeapDumpCollector heapDumpCollector, ThreadDumpCollector threadDumpCollector,
                                         LogNativeFinalizer logNativeFinalizer, ArtifactValidator artifactValidator,
                                         ReferenceLeakRegistry referenceLeakRegistry, SimulationFlags simulationFlags,
                                         SimulatorLimitsProperties limits) {
        this.scenarioRegistry = scenarioRegistry;
        this.runIdentifiers = runIdentifiers;
        this.runDirectoryManager = runDirectoryManager;
        this.correlationLogger = correlationLogger;
        this.groundTruthWriter = groundTruthWriter;
        this.manifestWriter = manifestWriter;
        this.heapDumpCollector = heapDumpCollector;
        this.threadDumpCollector = threadDumpCollector;
        this.logNativeFinalizer = logNativeFinalizer;
        this.artifactValidator = artifactValidator;
        this.referenceLeakRegistry = referenceLeakRegistry;
        this.simulationFlags = simulationFlags;
        this.limits = limits;
    }

    public List<ScenarioDefinition> listScenarios() {
        return scenarioRegistry.listAll();
    }

    public ScenarioDefinition getScenario(String scenarioId) {
        return scenarioRegistry.getDefinition(scenarioId);
    }

    public RunState start(String scenarioId) {
        if (!simulationFlags.enabled()) {
            throw new OrchestrationExceptions.SimulationDisabledException();
        }
        ScenarioDefinition definition = scenarioRegistry.getDefinition(scenarioId);
        if (!definition.enabled()) {
            throw new OrchestrationExceptions.ScenarioDisabledException(scenarioId);
        }
        RunState currentlyActive = activeRun.get();
        if (currentlyActive != null && (currentlyActive.status() == ScenarioStatus.ACTIVE
                || currentlyActive.status() == ScenarioStatus.CAPTURING)) {
            throw new OrchestrationExceptions.ScenarioAlreadyActiveException(
                    currentlyActive.correlation().scenarioId(), currentlyActive.correlation().runId());
        }

        String runId = runIdentifiers.nextRunId();
        String correlationId = runIdentifiers.correlationIdFor(runId);
        long processId = ProcessHandle.current().pid();
        CorrelationContext ctx = new CorrelationContext(runId, scenarioId, correlationId, processId, simulationFlags.randomSeed());

        Path runDirectory = runDirectoryManager.createRunDirectory(runId);
        copyEffectiveConfig(runId);

        RunState runState = new RunState(ctx, runDirectory);
        runsById.put(runId, runState);
        activeRun.set(runState);

        Scenario handle = scenarioRegistry.getHandle(scenarioId);
        handle.activate(ctx);

        int maxDuration = definition.safety().maxDurationSeconds();
        if (definition.safety().autoStop()) {
            ScheduledFuture<?> watchdog = watchdogExecutor.schedule(() -> autoStop(runId), maxDuration, TimeUnit.SECONDS);
            watchdogTasks.put(runId, watchdog);
        }

        writeRuntimeMetadata(runState);
        return runState;
    }

    private void autoStop(String runId) {
        RunState runState = runsById.get(runId);
        if (runState == null || runState.status() != ScenarioStatus.ACTIVE) {
            return;
        }
        runState.recordEvent("AUTO_STOP", "max_scenario_duration_seconds exceeded - safety watchdog stopping scenario");
        stop(runState.correlation().scenarioId(), runId);
    }

    public Map<String, Object> capture(String scenarioId, String runId, List<String> artifacts, Map<String, String> sizesOverride) {
        RunState runState = requireRun(runId);
        requireMatchingScenario(runState, scenarioId);
        runState.setStatus(ScenarioStatus.CAPTURING);
        CorrelationContext ctx = runState.correlation();

        List<String> requested = (artifacts == null || artifacts.isEmpty())
                ? List.of("logs", "memory", "execution_state") : artifacts;
        Map<String, String> sizes = sizesOverride == null ? Map.of() : sizesOverride;
        List<String> captured = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (String artifactType : requested) {
            try {
                switch (artifactType) {
                    case "logs" -> captureLogs(ctx, runState);
                    case "memory" -> captureMemory(ctx, runState, resolveTargetBytes(sizes, "memory", 500_000_000L));
                    case "execution_state" -> captureExecutionState(ctx, runState);
                    default -> {
                        warnings.add("Unknown artifact type requested: " + artifactType);
                        continue;
                    }
                }
                captured.add(artifactType);
            } catch (Exception e) {
                warnings.add("Capture failed for '" + artifactType + "': " + e.getMessage());
                runState.recordEvent("CAPTURE_FAILED", artifactType + ": " + e.getMessage());
            }
        }

        Path expectedFindings = groundTruthWriter.writeExpectedFindings(ctx);
        Path correlationMap = groundTruthWriter.writeSourceCorrelationMap(ctx);
        Path generationReport = writeGenerationReport(runState, captured, warnings);

        runState.recordEvent("CAPTURE_COMPLETE", "Captured=" + captured + " warnings=" + warnings.size());
        runState.setStatus(ScenarioStatus.ACTIVE);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("manifestPath", manifestWriter.manifestPath(runId).toString());
        result.put("capturedArtifacts", captured);
        result.put("warnings", warnings);
        result.put("expectedFindingsPath", expectedFindings.toString());
        result.put("sourceCorrelationMapPath", correlationMap.toString());
        result.put("generationReportPath", generationReport.toString());
        return result;
    }

    private long resolveTargetBytes(Map<String, String> sizes, String type, long defaultBytes) {
        String raw = sizes.get(type);
        return raw == null ? defaultBytes : SizeParser.parseToBytes(raw);
    }

    private void captureLogs(CorrelationContext ctx, RunState runState) {
        NativeCaptureResult result = logNativeFinalizer.finalizeCapture(ctx);
        appendManifestEntry(ctx, "logs", "native", result, ".log", "json_lines", false, "IFE_LOG_PARSER");
        runState.recordEvent("CAPTURE_LOGS", "native log finalized at " + result.actualSizeBytes() + " bytes (as-captured)");
    }

    private void captureMemory(CorrelationContext ctx, RunState runState, long targetBytes) {
        NativeCaptureResult result = heapDumpCollector.capture(ctx, targetBytes, MEMORY_SIZE_TOLERANCE_PERCENT);
        appendManifestEntry(ctx, "memory", "native", result, ".hprof", "hprof", true, "IFE_JAVA_HPROF_PARSER");
        runState.recordEvent("CAPTURE_MEMORY", "native heap dump captured: " + result.actualSizeBytes()
                + " bytes, target=" + targetBytes + ", status=" + result.validationStatus());
    }

    private void captureExecutionState(CorrelationContext ctx, RunState runState) {
        NativeCaptureResult result = threadDumpCollector.capture(ctx);
        appendManifestEntry(ctx, "execution_state", "native", result, ".jstack", "jvm_thread_dump", false, "IFE_JAVA_THREAD_PARSER");
        runState.recordEvent("CAPTURE_EXECUTION_STATE", "native thread dump captured: " + result.actualSizeBytes() + " bytes (as-captured)");
    }

    private void appendManifestEntry(CorrelationContext ctx, String artifactType, String mode, NativeCaptureResult result,
                                      String extension, String format, boolean binary, String parserProfile) {
        String sha256;
        try {
            sha256 = ChecksumUtil.sha256(result.file());
        } catch (IOException e) {
            sha256 = "";
        }
        double deviation = result.requestedSizeBytes() > 0 ? result.sizeDeviationPercent() : 0.0;
        String fullPath = result.file().toString();
        ArtifactManifestEntry entry = new ArtifactManifestEntry(
                UUID.randomUUID().toString(), artifactType, mode, result.file().getFileName().toString(), fullPath,
                format, extension, binary,
                Math.max(result.requestedSizeBytes(), 0), result.actualSizeBytes(), deviation, sha256,
                result.captureMethod(), Instant.now().toString(), ctx.processId(), "21", ctx.scenarioId(), ctx.runId(),
                ctx.correlationId(), result.validationStatus(), parserProfile);
        manifestWriter.append(ctx.runId(), entry);
    }

    public RunState stop(String scenarioId, String runId) {
        RunState runState = requireRun(runId);
        requireMatchingScenario(runState, scenarioId);
        Scenario handle = scenarioRegistry.getHandle(scenarioId);
        handle.stop();
        runState.setStatus(ScenarioStatus.STOPPED);
        runState.recordEvent("STOP", "Scenario stopped and resources released");
        ScheduledFuture<?> watchdog = watchdogTasks.remove(runId);
        if (watchdog != null) {
            watchdog.cancel(false);
        }
        activeRun.compareAndSet(runState, null);
        correlationLogger.releaseRun(runId);
        return runState;
    }

    public void reset() {
        RunState runState = activeRun.get();
        if (runState != null) {
            try {
                stop(runState.correlation().scenarioId(), runState.correlation().runId());
            } catch (RuntimeException ignored) {
                // best-effort kill switch
            }
        }
        referenceLeakRegistry.clear();
        activeRun.set(null);
    }

    public RunState status(String runId) {
        return requireRun(runId);
    }

    public List<ArtifactManifestEntry> artifacts(String runId) {
        requireRun(runId);
        return manifestWriter.readAll(runId);
    }

    public Map<String, Object> validate(String runId) {
        RunState runState = requireRun(runId);
        List<ArtifactManifestEntry> entries = manifestWriter.readAll(runId);
        List<ArtifactValidationResult> results = new ArrayList<>();
        boolean allValid = true;
        for (ArtifactManifestEntry entry : entries) {
            ArtifactValidationResult validation = artifactValidator.validate(entry);
            results.add(validation);
            if (validation.overallStatus().equals("INVALID")) {
                allValid = false;
            }
        }
        String overallStatus = entries.isEmpty() ? "NOT_SUPPORTED" : (allValid ? "VALID" : "INVALID");

        Path reportPath = runDirectoryManager.reportsDir(runId).resolve("validation-report.json");
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("runId", runId);
        report.put("scenarioId", runState.correlation().scenarioId());
        report.put("generatedAt", Instant.now().toString());
        report.put("overallStatus", overallStatus);
        report.put("results", results);
        writeJson(reportPath, report);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("runId", runId);
        response.put("overallStatus", overallStatus);
        response.put("validationReportPath", reportPath.toString());
        response.put("results", results);
        return response;
    }

    private RunState requireRun(String runId) {
        RunState runState = runsById.get(runId);
        if (runState == null) {
            throw new OrchestrationExceptions.UnknownRunException(runId);
        }
        return runState;
    }

    private void requireMatchingScenario(RunState runState, String scenarioId) {
        if (!runState.correlation().scenarioId().equals(scenarioId)) {
            throw new OrchestrationExceptions.RunScenarioMismatchException(
                    runState.correlation().runId(), runState.correlation().scenarioId(), scenarioId);
        }
    }

    private void copyEffectiveConfig(String runId) {
        Path configDir = runDirectoryManager.configDir(runId);
        copyIfExists(Path.of("simulator-config.yaml"), configDir.resolve("effective-config.yaml"));
        copyIfExists(Path.of("ife-compatibility-profile.yaml"), configDir.resolve("ife-compatibility-profile.yaml"));
    }

    private void copyIfExists(Path source, Path target) {
        try {
            if (Files.exists(source)) {
                Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // Missing root config files are non-fatal; the run can proceed without a config snapshot.
        }
    }

    private void writeRuntimeMetadata(RunState runState) {
        CorrelationContext ctx = runState.correlation();
        Map<String, Object> processMetadata = new LinkedHashMap<>();
        processMetadata.put("runId", ctx.runId());
        processMetadata.put("scenarioId", ctx.scenarioId());
        processMetadata.put("correlationId", ctx.correlationId());
        processMetadata.put("processId", ctx.processId());
        processMetadata.put("randomSeed", ctx.randomSeed());
        processMetadata.put("javaVersion", System.getProperty("java.version"));
        processMetadata.put("startedAt", runState.startedAt());
        writeJson(runDirectoryManager.runtimeDir(ctx.runId()).resolve("process-metadata.json"), processMetadata);
        writeJson(runDirectoryManager.runtimeDir(ctx.runId()).resolve("scenario-timeline.json"), runState.timeline());
        writeJson(runDirectoryManager.runtimeDir(ctx.runId()).resolve("metrics.json"), Map.of("note", "populated at capture time"));
    }

    private Path writeGenerationReport(RunState runState, List<String> captured, List<String> warnings) {
        CorrelationContext ctx = runState.correlation();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("runId", ctx.runId());
        report.put("scenarioId", ctx.scenarioId());
        report.put("correlationId", ctx.correlationId());
        report.put("generatedAt", Instant.now().toString());
        report.put("capturedArtifacts", captured);
        report.put("warnings", warnings);
        report.put("timeline", runState.timeline());
        report.put("operationalCeilingBytes", limits.operationalCeilingBytes());
        report.put("hardCeilingBytes", limits.hardCeilingBytes());
        report.put("maxTotalPlannedOutputBytes", limits.maxTotalPlannedOutputBytes());
        Path path = runDirectoryManager.reportsDir(ctx.runId()).resolve("generation-report.json");
        writeJson(path, report);
        writeJson(runDirectoryManager.runtimeDir(ctx.runId()).resolve("scenario-timeline.json"), runState.timeline());
        return path;
    }

    private void writeJson(Path path, Object value) {
        try {
            Files.createDirectories(path.getParent());
            jsonMapper.writeValue(path.toFile(), value);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write JSON report at " + path, e);
        }
    }

    @PreDestroy
    public void shutdown() {
        watchdogExecutor.shutdownNow();
    }
}
