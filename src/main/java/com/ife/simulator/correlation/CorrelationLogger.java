package com.ife.simulator.correlation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ife.simulator.common.RunDirectoryManager;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Writes one structured JSON-Lines log record per event into the run's native log file
 * under artifacts/native/logs/&lt;run-id&gt;.log. This is the "native" log artifact: it
 * reflects exactly what the scenario naturally produces (as-captured), it is never
 * size-targeted, and it is never modified after being appended to.
 */
@Component
public class CorrelationLogger {

    private final RunDirectoryManager runDirectoryManager;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, ReentrantLock> runLocks = new ConcurrentHashMap<>();

    public CorrelationLogger(RunDirectoryManager runDirectoryManager) {
        this.runDirectoryManager = runDirectoryManager;
    }

    public Path nativeLogFile(String runId) {
        return runDirectoryManager.nativeDir(runId, "logs").resolve(runId + ".log");
    }

    public void log(CorrelationContext ctx, String level, String eventId, String component,
                     String operation, String sourceFile, int sourceLine, String message,
                     Map<String, Object> metrics) {
        ReentrantLock lock = runLocks.computeIfAbsent(ctx.runId(), k -> new ReentrantLock());
        lock.lock();
        try {
            Path file = nativeLogFile(ctx.runId());
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("timestamp", Instant.now().toString());
            record.put("level", level);
            record.put("event_id", eventId);
            record.put("run_id", ctx.runId());
            record.put("scenario_id", ctx.scenarioId());
            record.put("correlation_id", ctx.correlationId());
            record.put("process_id", ctx.processId());
            record.put("thread_or_worker", Thread.currentThread().getName());
            record.put("component", component);
            record.put("operation", operation);
            record.put("source_file", sourceFile);
            record.put("source_line", sourceLine);
            record.put("message", message);
            record.put("metrics", metrics == null ? Map.of() : metrics);

            String json = objectMapper.writeValueAsString(record);
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                writer.write(json);
                writer.write(System.lineSeparator());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write correlation log for run " + ctx.runId(), e);
        } finally {
            lock.unlock();
        }
    }

    public void releaseRun(String runId) {
        runLocks.remove(runId);
    }
}
