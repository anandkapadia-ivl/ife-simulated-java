package com.ife.simulator.scenarios.pools;

import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import com.ife.simulator.domain.Scenario;
import com.ife.simulator.infrastructure.mocks.MockConnectionPool;
import com.ife.simulator.infrastructure.mocks.MockDbConnection;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JAVA-POOL-CONNECTION-EXHAUSTION-001: a fixed-size {@link MockConnectionPool} has every
 * connection borrowed and held indefinitely by "holder" workers (simulating a slow-query /
 * leaked-connection pattern), while additional "caller" workers repeatedly try to borrow and
 * time out - genuine pool exhaustion, entirely in-process.
 */
@Component
public class ConnectionExhaustionScenario implements Scenario {

    public static final String SCENARIO_ID = "JAVA-POOL-CONNECTION-EXHAUSTION-001";
    public static final String POOL_STARVATION_MARKER = "IfePoolStarvationMarker";
    private static final int POOL_SIZE = 10;
    private static final int CALLER_COUNT = 20;
    private static final long BORROW_TIMEOUT_MS = 500;

    private final CorrelationLogger logger;
    private volatile MockConnectionPool pool;
    private volatile ExecutorService executor;
    private final AtomicBoolean active = new AtomicBoolean(false);

    public ConnectionExhaustionScenario(CorrelationLogger logger) {
        this.logger = logger;
    }

    @Override
    public String scenarioId() {
        return SCENARIO_ID;
    }

    @Override
    public synchronized void activate(CorrelationContext ctx) {
        if (active.get()) {
            throw new IllegalStateException("ConnectionExhaustionScenario is already active");
        }
        active.set(true);
        pool = new MockConnectionPool(POOL_SIZE);

        int totalWorkers = POOL_SIZE + CALLER_COUNT;
        AtomicInteger holderIndex = new AtomicInteger(0);
        AtomicInteger callerIndex = new AtomicInteger(0);
        ThreadFactory threadFactory = runnable -> new Thread(runnable, "ife-pool-worker-pending");
        executor = Executors.newFixedThreadPool(totalWorkers, threadFactory);

        logger.log(ctx, "INFO", "IFE_SCENARIO_JAVA_POOL_EXHAUSTION_001", "ConnectionExhaustionScenario",
                "activate", "ConnectionExhaustionScenario.java", 52,
                "Scenario activated: pool size " + POOL_SIZE + " will be fully borrowed and held",
                Map.of("poolSize", POOL_SIZE, "callerCount", CALLER_COUNT));

        List<Runnable> holderTasks = new ArrayList<>();
        for (int i = 0; i < POOL_SIZE; i++) {
            int index = holderIndex.incrementAndGet();
            holderTasks.add(() -> {
                Thread.currentThread().setName("ife-pool-holder-" + index);
                runHolder(ctx);
            });
        }
        List<Runnable> callerTasks = new ArrayList<>();
        for (int i = 0; i < CALLER_COUNT; i++) {
            int index = callerIndex.incrementAndGet();
            callerTasks.add(() -> {
                Thread.currentThread().setName("ife-pool-caller-" + index);
                runCaller(ctx);
            });
        }
        holderTasks.forEach(executor::submit);
        callerTasks.forEach(executor::submit);
    }

    private void runHolder(CorrelationContext ctx) {
        try {
            MockDbConnection connection = pool.borrow(2, TimeUnit.SECONDS);
            logger.log(ctx, "INFO", "IFE_SCENARIO_JAVA_POOL_EXHAUSTION_001", "ConnectionExhaustionScenario",
                    "runHolder", "ConnectionExhaustionScenario.java", 78,
                    "Connection borrowed and held indefinitely (simulated slow query / leak)",
                    Map.of("connectionId", connection.connectionId()));
            while (active.get() && !Thread.currentThread().isInterrupted()) {
                Thread.sleep(1000);
            }
            pool.release(connection);
        } catch (TimeoutException | InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void runCaller(CorrelationContext ctx) {
        while (active.get() && !Thread.currentThread().isInterrupted()) {
            try {
                MockDbConnection connection = pool.borrow(BORROW_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                pool.release(connection);
            } catch (TimeoutException e) {
                IfePoolStarvationException starvation = new IfePoolStarvationException(
                        POOL_STARVATION_MARKER + ": caller " + Thread.currentThread().getName()
                                + " timed out waiting for a connection; pool fully exhausted");
                logger.log(ctx, "WARN", "IFE_SCENARIO_JAVA_POOL_EXHAUSTION_001", "ConnectionExhaustionScenario",
                        "runCaller", "ConnectionExhaustionScenario.java", 96,
                        starvation.getMessage(),
                        Map.of("marker", POOL_STARVATION_MARKER,
                                "borrowedCount", pool.borrowedCount(),
                                "waitingCallers", pool.waitingCallers()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Override
    public synchronized void stop() {
        active.set(false);
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Override
    public boolean isActive() {
        return active.get();
    }
}
