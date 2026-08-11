package com.ife.simulator.domain;

/**
 * One row of artifact-manifest.json describing a single generated artifact variant.
 * {@code filename} is the bare file name; {@code path} is where to actually find it on disk
 * (relative to the project root). Native entries (written by this application) set both to
 * the same value; synthetic entries (appended by generate_synthetic_artifacts.py) always set
 * both explicitly too - readers must resolve the file via {@code path}, not {@code filename}.
 */
public record ArtifactManifestEntry(
        String artifactId,
        String artifactType,
        String mode,
        String filename,
        String path,
        String format,
        String extension,
        boolean binary,
        long requestedSizeBytes,
        long actualSizeBytes,
        double sizeDeviationPercent,
        String sha256,
        String captureMethod,
        String captureTimestamp,
        long processId,
        String runtimeVersion,
        String scenarioId,
        String runId,
        String correlationId,
        String validationStatus,
        String ifeParserProfile
) {
}
