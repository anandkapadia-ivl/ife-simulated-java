package com.ife.simulator.infrastructure.diagnostics;

import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Finalizes the native log artifact. The file itself is already being written incrementally,
 * one structured JSON-Lines record per event, by {@link CorrelationLogger} while the scenario
 * runs; this class simply measures the "as-captured" result for the manifest once capture is
 * requested - it does not size-target or otherwise rewrite the log.
 */
@Component
public class LogNativeFinalizer {

    private final CorrelationLogger correlationLogger;

    public LogNativeFinalizer(CorrelationLogger correlationLogger) {
        this.correlationLogger = correlationLogger;
    }

    public NativeCaptureResult finalizeCapture(CorrelationContext ctx) {
        Path file = correlationLogger.nativeLogFile(ctx.runId());
        long actualBytes;
        try {
            actualBytes = Files.exists(file) ? Files.size(file) : 0L;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to inspect native log file: " + file, e);
        }
        String status = actualBytes > 0 ? "VALID" : "CAPTURE_FAILED";
        return new NativeCaptureResult(file, -1, actualBytes, 0.0, status,
                "in-process structured JSON-Lines logger (as-captured, not size-targeted)");
    }
}
