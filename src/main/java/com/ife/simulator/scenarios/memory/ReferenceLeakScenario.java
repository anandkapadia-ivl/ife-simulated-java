package com.ife.simulator.scenarios.memory;

import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import com.ife.simulator.domain.Scenario;
import com.ife.simulator.workload.WorkloadGenerator;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JAVA-MEM-REFERENCE-LEAK-001: continuously creates simulated request payloads and retains
 * them in the static {@link ReferenceLeakRegistry}, which is never cleared during the
 * scenario's lifetime. This is a genuine, unbounded static-collection retention leak, driven
 * by a small fixed pool of named worker threads.
 */
@Component
public class ReferenceLeakScenario implements Scenario {

    public static final String SCENARIO_ID = "JAVA-MEM-REFERENCE-LEAK-001";
    private static final int WORKER_COUNT = 8;
    private static final int MIN_PAYLOAD_BYTES = 64 * 1024;
    private static final int MAX_PAYLOAD_BYTES = 256 * 1024;

    private final ReferenceLeakRegistry registry;
    private final CorrelationLogger logger;

    private volatile ExecutorService executor;
    private volatile boolean active = false;
    private final AtomicInteger requestCounter = new AtomicInteger(0);

    public ReferenceLeakScenario(ReferenceLeakRegistry registry, CorrelationLogger logger) {
        this.registry = registry;
        this.logger = logger;
    }

    @Override
    public String scenarioId() {
        return SCENARIO_ID;
    }

    @Override
    public synchronized void activate(CorrelationContext ctx) {
        if (active) {
            throw new IllegalStateException("ReferenceLeakScenario is already active");
        }
        active = true;
        WorkloadGenerator workload = new WorkloadGenerator(ctx.randomSeed());
        AtomicInteger threadIndex = new AtomicInteger(0);
        ThreadFactory threadFactory = runnable -> new Thread(runnable, "ife-worker-refleak-" + threadIndex.incrementAndGet());
        executor = Executors.newFixedThreadPool(WORKER_COUNT, threadFactory);

        logger.log(ctx, "INFO", "IFE_SCENARIO_JAVA_REFERENCE_LEAK_001", "ReferenceLeakScenario",
                "activate", "ReferenceLeakScenario.java", 45,
                "Scenario activated: unbounded static registry retention starting",
                Map.of("workerCount", WORKER_COUNT));

        for (int i = 0; i < WORKER_COUNT; i++) {
            executor.submit(() -> workerLoop(ctx, workload));
        }
    }

    private void workerLoop(CorrelationContext ctx, WorkloadGenerator workload) {
        while (active && !Thread.currentThread().isInterrupted()) {
            int requestNumber = requestCounter.incrementAndGet();
            String requestId = ctx.runId() + "-REQ-" + requestNumber;
            int size = MIN_PAYLOAD_BYTES + workload.nextInt(MAX_PAYLOAD_BYTES - MIN_PAYLOAD_BYTES);
            SimulatedCustomerPayload payload = new SimulatedCustomerPayload(requestId, ctx.correlationId(), workload.randomPayload(size));
            IfeLeakMarker marker = new IfeLeakMarker(payload, ctx.scenarioId(), ctx.runId());
            registry.retain(requestId, marker);

            if (requestNumber % 200 == 0) {
                logger.log(ctx, "INFO", "IFE_SCENARIO_JAVA_REFERENCE_LEAK_001", "ReferenceLeakScenario",
                        "processRequest", "ReferenceLeakScenario.java", 78,
                        "Registry retention growing; no cleanup performed",
                        Map.of("retainedEntries", registry.size(), "retainedBytesEstimate", registry.retainedBytesEstimate()));
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Override
    public synchronized void stop() {
        active = false;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Override
    public boolean isActive() {
        return active;
    }
}
