package com.ife.simulator.correlation;

import com.ife.simulator.common.RunDirectoryManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CorrelationLoggerTest {

    private final RunDirectoryManager runDirectoryManager = new RunDirectoryManager();
    private final CorrelationLogger correlationLogger = new CorrelationLogger(runDirectoryManager);
    private final RunIdentifiers runIdentifiers = new RunIdentifiers();
    private String runId;

    @AfterEach
    void cleanup() throws IOException {
        if (runId != null) {
            Path runRoot = runDirectoryManager.runRoot(runId);
            deleteRecursively(runRoot);
        }
    }

    @Test
    void writesOneStructuredJsonLinePerEventWithAllRequiredFields() throws IOException {
        runId = "RUN-TEST-CORRLOG-0001";
        String correlationId = runIdentifiers.correlationIdFor(runId);
        CorrelationContext ctx = new CorrelationContext(runId, "JAVA-MEM-REFERENCE-LEAK-001", correlationId, 999L, 7L);
        runDirectoryManager.createRunDirectory(runId);

        correlationLogger.log(ctx, "INFO", "IFE_SCENARIO_JAVA_REFERENCE_LEAK_001", "TestComponent",
                "testOperation", "Test.java", 10, "first event", Map.of("k", 1));
        correlationLogger.log(ctx, "WARN", "IFE_SCENARIO_JAVA_REFERENCE_LEAK_001", "TestComponent",
                "testOperation", "Test.java", 20, "second event", Map.of("k", 2));

        Path logFile = correlationLogger.nativeLogFile(runId);
        assertTrue(Files.exists(logFile));
        List<String> lines = Files.readAllLines(logFile);
        assertEquals(2, lines.size());

        ObjectMapper mapper = new ObjectMapper();
        JsonNode first = mapper.readTree(lines.get(0));
        assertEquals("INFO", first.get("level").asText());
        assertEquals("IFE_SCENARIO_JAVA_REFERENCE_LEAK_001", first.get("event_id").asText());
        assertEquals(runId, first.get("run_id").asText());
        assertEquals("JAVA-MEM-REFERENCE-LEAK-001", first.get("scenario_id").asText());
        assertEquals(correlationId, first.get("correlation_id").asText());
        assertEquals(999, first.get("process_id").asInt());
        assertEquals("TestComponent", first.get("component").asText());
        assertEquals("testOperation", first.get("operation").asText());
        assertEquals("Test.java", first.get("source_file").asText());
        assertEquals(10, first.get("source_line").asInt());
        assertEquals("first event", first.get("message").asText());
        assertTrue(first.has("timestamp"));
        assertTrue(first.has("thread_or_worker"));

        JsonNode second = mapper.readTree(lines.get(1));
        assertEquals("WARN", second.get("level").asText());
        assertEquals("second event", second.get("message").asText());
    }

    private void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (var stream = Files.walk(path)) {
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
