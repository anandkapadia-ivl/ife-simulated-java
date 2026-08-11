package com.ife.simulator.api;

import com.ife.simulator.domain.ScenarioDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end walkthrough against a real running application instance: health, scenario
 * listing, start, status, native execution-state capture, artifact listing, validation, and
 * stop - exercising JAVA-CONC-THREAD-DEADLOCK-001 because it reaches its failure condition
 * (and therefore produces interesting execution-state evidence) within a few seconds without
 * requiring a multi-hundred-megabyte heap dump.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {"ife.simulation.enabled=true", "ife.simulation.environment-name=test"})
class FullScenarioLifecycleIntegrationTest {

    @LocalServerPort
    private int port;

    private final TestRestTemplate rest = new TestRestTemplate();
    private String runId;

    @AfterEach
    void cleanup() throws IOException {
        if (runId != null) {
            Path runRoot = Path.of("generated-runs", runId);
            if (Files.exists(runRoot)) {
                try (var stream = Files.walk(runRoot)) {
                    stream.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                            .forEach(p -> {
                                try {
                                    Files.deleteIfExists(p);
                                } catch (IOException ignored) {
                                }
                            });
                }
            }
        }
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    @Test
    void fullLifecycleAgainstTheThreadDeadlockScenario() throws InterruptedException, IOException {
        ResponseEntity<ApiDtos.HealthResponse> health = rest.getForEntity(url("/health"), ApiDtos.HealthResponse.class);
        assertEquals(HttpStatus.OK, health.getStatusCode());
        assertEquals("UP", health.getBody().status());

        ResponseEntity<ScenarioDefinition[]> scenarios = rest.getForEntity(url("/api/v1/scenarios"), ScenarioDefinition[].class);
        assertEquals(HttpStatus.OK, scenarios.getStatusCode());
        assertEquals(3, scenarios.getBody().length);

        ResponseEntity<ApiDtos.StartResponse> start = rest.postForEntity(
                url("/api/v1/scenarios/JAVA-CONC-THREAD-DEADLOCK-001/start"), null, ApiDtos.StartResponse.class);
        assertEquals(HttpStatus.OK, start.getStatusCode());
        runId = start.getBody().runId();
        assertTrue(runId.startsWith("RUN-"));
        assertEquals("ACTIVE", start.getBody().status());

        ResponseEntity<ApiDtos.StatusResponse> status = rest.getForEntity(
                url("/api/v1/runs/" + runId + "/status"), ApiDtos.StatusResponse.class);
        assertEquals("ACTIVE", status.getBody().status());
        assertEquals("JAVA-CONC-THREAD-DEADLOCK-001", status.getBody().scenarioId());

        // Give the two worker threads time to genuinely deadlock.
        Thread.sleep(3000);

        ApiDtos.CaptureRequest captureRequest = new ApiDtos.CaptureRequest(runId, List.of("execution_state"), Map.of(), "native");
        ResponseEntity<ApiDtos.CaptureResponse> capture = rest.postForEntity(
                url("/api/v1/scenarios/JAVA-CONC-THREAD-DEADLOCK-001/capture"), captureRequest, ApiDtos.CaptureResponse.class);
        assertEquals(HttpStatus.OK, capture.getStatusCode());
        assertTrue(capture.getBody().capturedArtifacts().contains("execution_state"));

        ResponseEntity<ApiDtos.ArtifactsResponse> artifacts = rest.getForEntity(
                url("/api/v1/runs/" + runId + "/artifacts"), ApiDtos.ArtifactsResponse.class);
        assertEquals(1, artifacts.getBody().artifacts().size());
        assertEquals("execution_state", artifacts.getBody().artifacts().get(0).artifactType());

        String threadDumpContent = Files.readString(Path.of(artifacts.getBody().artifacts().get(0).path()));
        assertTrue(threadDumpContent.contains("ife-worker-deadlock-A"));
        assertTrue(threadDumpContent.contains("ife-worker-deadlock-B"));

        ResponseEntity<ApiDtos.ValidateResponse> validate = rest.postForEntity(
                url("/api/v1/runs/" + runId + "/validate"), null, ApiDtos.ValidateResponse.class);
        assertEquals(HttpStatus.OK, validate.getStatusCode());
        assertEquals("VALID", validate.getBody().overallStatus());

        ApiDtos.StopRequest stopRequest = new ApiDtos.StopRequest(runId);
        ResponseEntity<ApiDtos.StopResponse> stop = rest.postForEntity(
                url("/api/v1/scenarios/JAVA-CONC-THREAD-DEADLOCK-001/stop"), stopRequest, ApiDtos.StopResponse.class);
        assertEquals(HttpStatus.OK, stop.getStatusCode());
        assertEquals("STOPPED", stop.getBody().status());
    }

    @Test
    void startingAnUnknownScenarioReturnsNotFound() {
        ResponseEntity<ApiDtos.ErrorResponse> response = rest.postForEntity(
                url("/api/v1/scenarios/NOT-A-REAL-SCENARIO/start"), null, ApiDtos.ErrorResponse.class);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
