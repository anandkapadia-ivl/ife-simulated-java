package com.ife.simulator.api;

import com.ife.simulator.domain.ArtifactManifestEntry;
import com.ife.simulator.domain.TimelineEvent;
import com.ife.simulator.infrastructure.diagnostics.ArtifactValidationResult;

import java.util.List;
import java.util.Map;

/** Request/response payloads for the REST control surface (section 9.1 of the master prompt). */
public final class ApiDtos {

    private ApiDtos() {
    }

    public record HealthResponse(String status) {
    }

    public record StartResponse(String runId, String scenarioId, String correlationId, String status, String runDirectory) {
    }

    public record CaptureRequest(String runId, List<String> artifacts, Map<String, String> sizes, String mode) {
    }

    public record CaptureResponse(String runId, String manifestPath, List<String> capturedArtifacts, List<String> warnings) {
    }

    public record StopRequest(String runId) {
    }

    public record StopResponse(String runId, String scenarioId, String status) {
    }

    public record ResetResponse(String status, String message) {
    }

    public record StatusResponse(String runId, String scenarioId, String correlationId, String status,
                                  String startedAt, String stoppedAt, List<TimelineEvent> timeline, String runDirectory) {
    }

    public record ArtifactsResponse(String runId, List<ArtifactManifestEntry> artifacts) {
    }

    public record ValidateResponse(String runId, String overallStatus, String validationReportPath,
                                    List<ArtifactValidationResult> results) {
    }

    public record ErrorResponse(String error, String message) {
    }
}
