package com.ife.simulator.correlation;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Generates run_id / correlation_id pairs.
 * Format: RUN-&lt;yyyyMMdd-HHmmss&gt;-&lt;4-digit-seq&gt; and CORR-&lt;run_id&gt;.
 */
@Component
public class RunIdentifiers {

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private final AtomicInteger sequence = new AtomicInteger(0);

    public String nextRunId() {
        String timestamp = LocalDateTime.now().format(TIMESTAMP_FORMAT);
        int seq = sequence.incrementAndGet();
        return String.format("RUN-%s-%04d", timestamp, seq);
    }

    public String correlationIdFor(String runId) {
        return "CORR-" + runId;
    }
}
