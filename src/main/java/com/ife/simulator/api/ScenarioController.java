package com.ife.simulator.api;

import com.ife.simulator.application.ScenarioOrchestrationService;
import com.ife.simulator.domain.RunState;
import com.ife.simulator.domain.ScenarioDefinition;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/scenarios")
public class ScenarioController {

    private final ScenarioOrchestrationService orchestrationService;

    public ScenarioController(ScenarioOrchestrationService orchestrationService) {
        this.orchestrationService = orchestrationService;
    }

    @GetMapping
    public List<ScenarioDefinition> listScenarios() {
        return orchestrationService.listScenarios();
    }

    @GetMapping("/{scenarioId}")
    public ScenarioDefinition getScenario(@PathVariable String scenarioId) {
        return orchestrationService.getScenario(scenarioId);
    }

    @PostMapping("/{scenarioId}/start")
    public ApiDtos.StartResponse start(@PathVariable String scenarioId) {
        RunState runState = orchestrationService.start(scenarioId);
        return new ApiDtos.StartResponse(
                runState.correlation().runId(),
                runState.correlation().scenarioId(),
                runState.correlation().correlationId(),
                runState.status().name(),
                runState.runDirectory().toString());
    }

    @PostMapping("/{scenarioId}/capture")
    public ApiDtos.CaptureResponse capture(@PathVariable String scenarioId, @RequestBody ApiDtos.CaptureRequest request) {
        Map<String, Object> result = orchestrationService.capture(
                scenarioId, request.runId(), request.artifacts(), request.sizes());
        @SuppressWarnings("unchecked")
        List<String> captured = (List<String>) result.get("capturedArtifacts");
        @SuppressWarnings("unchecked")
        List<String> warnings = (List<String>) result.get("warnings");
        return new ApiDtos.CaptureResponse(request.runId(), (String) result.get("manifestPath"), captured, warnings);
    }

    @PostMapping("/{scenarioId}/stop")
    public ApiDtos.StopResponse stop(@PathVariable String scenarioId, @RequestBody ApiDtos.StopRequest request) {
        RunState runState = orchestrationService.stop(scenarioId, request.runId());
        return new ApiDtos.StopResponse(runState.correlation().runId(), runState.correlation().scenarioId(), runState.status().name());
    }

    @PostMapping("/reset")
    public ApiDtos.ResetResponse reset() {
        orchestrationService.reset();
        return new ApiDtos.ResetResponse("RESET", "Any active scenario was force-stopped and leak state cleared");
    }
}
