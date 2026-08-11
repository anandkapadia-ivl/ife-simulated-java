package com.ife.simulator.common;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Creates and resolves the on-disk run directory tree defined by the IFE simulator
 * run-directory contract:
 * generated-runs/{@code <run-id>}/{config,artifacts/native/{memory,execution-state,logs,optional},
 * artifacts/synthetic-size-stress/{memory,execution-state,logs},manifests,ground-truth,reports,runtime}
 */
@Component
public class RunDirectoryManager {

    private static final Path GENERATED_RUNS_ROOT = Path.of("generated-runs");

    public Path createRunDirectory(String runId) {
        Path root = GENERATED_RUNS_ROOT.resolve(runId);
        try {
            Files.createDirectories(root.resolve("config"));
            Files.createDirectories(root.resolve("artifacts/native/memory"));
            Files.createDirectories(root.resolve("artifacts/native/execution-state"));
            Files.createDirectories(root.resolve("artifacts/native/logs"));
            Files.createDirectories(root.resolve("artifacts/native/optional"));
            Files.createDirectories(root.resolve("artifacts/synthetic-size-stress/memory"));
            Files.createDirectories(root.resolve("artifacts/synthetic-size-stress/execution-state"));
            Files.createDirectories(root.resolve("artifacts/synthetic-size-stress/logs"));
            Files.createDirectories(root.resolve("manifests"));
            Files.createDirectories(root.resolve("ground-truth"));
            Files.createDirectories(root.resolve("reports"));
            Files.createDirectories(root.resolve("runtime"));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create run directory for " + runId, e);
        }
        return root;
    }

    public Path runRoot(String runId) {
        return GENERATED_RUNS_ROOT.resolve(runId);
    }

    public Path nativeDir(String runId, String artifactType) {
        return runRoot(runId).resolve("artifacts/native").resolve(toDirName(artifactType));
    }

    public Path syntheticDir(String runId, String artifactType) {
        return runRoot(runId).resolve("artifacts/synthetic-size-stress").resolve(toDirName(artifactType));
    }

    public Path manifestsDir(String runId) {
        return runRoot(runId).resolve("manifests");
    }

    public Path groundTruthDir(String runId) {
        return runRoot(runId).resolve("ground-truth");
    }

    public Path reportsDir(String runId) {
        return runRoot(runId).resolve("reports");
    }

    public Path runtimeDir(String runId) {
        return runRoot(runId).resolve("runtime");
    }

    public Path configDir(String runId) {
        return runRoot(runId).resolve("config");
    }

    private String toDirName(String artifactType) {
        return switch (artifactType) {
            case "execution_state" -> "execution-state";
            default -> artifactType;
        };
    }
}
