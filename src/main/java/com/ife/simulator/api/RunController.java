package com.ife.simulator.api;

import com.ife.simulator.application.ScenarioOrchestrationService;
import com.ife.simulator.domain.ArtifactManifestEntry;
import com.ife.simulator.domain.RunState;
import com.ife.simulator.infrastructure.diagnostics.ArtifactValidationResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/runs")
public class RunController {

    private final ScenarioOrchestrationService orchestrationService;

    public RunController(ScenarioOrchestrationService orchestrationService) {
        this.orchestrationService = orchestrationService;
    }

    @GetMapping("/{runId}/status")
    public ApiDtos.StatusResponse status(@PathVariable String runId) {
        RunState runState = orchestrationService.status(runId);
        return new ApiDtos.StatusResponse(
                runState.correlation().runId(),
                runState.correlation().scenarioId(),
                runState.correlation().correlationId(),
                runState.status().name(),
                runState.startedAt(),
                runState.stoppedAt(),
                runState.timeline(),
                runState.runDirectory().toString());
    }

    @GetMapping("/{runId}/artifacts")
    public ApiDtos.ArtifactsResponse artifacts(@PathVariable String runId) {
        List<ArtifactManifestEntry> entries = orchestrationService.artifacts(runId);
        return new ApiDtos.ArtifactsResponse(runId, entries);
    }

    @PostMapping("/{runId}/validate")
    public ApiDtos.ValidateResponse validate(@PathVariable String runId) {
        Map<String, Object> result = orchestrationService.validate(runId);
        @SuppressWarnings("unchecked")
        List<ArtifactValidationResult> results = (List<ArtifactValidationResult>) result.get("results");
        return new ApiDtos.ValidateResponse(runId, (String) result.get("overallStatus"),
                (String) result.get("validationReportPath"), results);
    }
}
