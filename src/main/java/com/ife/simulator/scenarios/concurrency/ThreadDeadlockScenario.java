package com.ife.simulator.scenarios.concurrency;

import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import com.ife.simulator.domain.Scenario;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * JAVA-CONC-THREAD-DEADLOCK-001: two named worker threads deadlock on two
 * {@link java.util.concurrent.locks.ReentrantLock}s acquired in opposite order. A background
 * detector thread confirms and logs the deadlock via {@code ThreadMXBean.findDeadlockedThreads()}.
 */
@Component
public class ThreadDeadlockScenario implements Scenario {

    public static final String SCENARIO_ID = "JAVA-CONC-THREAD-DEADLOCK-001";
    public static final String WORKER_A_NAME = "ife-worker-deadlock-A";
    public static final String WORKER_B_NAME = "ife-worker-deadlock-B";
    private static final String DETECTOR_NAME = "ife-detector-deadlock";

    private final CorrelationLogger logger;
    private volatile DeadlockCoordinator coordinator;
    private volatile Thread workerA;
    private volatile Thread workerB;
    private volatile Thread detector;
    private final AtomicBoolean active = new AtomicBoolean(false);

    public ThreadDeadlockScenario(CorrelationLogger logger) {
        this.logger = logger;
    }

    @Override
    public String scenarioId() {
        return SCENARIO_ID;
    }

    @Override
    public synchronized void activate(CorrelationContext ctx) {
        if (active.get()) {
            throw new IllegalStateException("ThreadDeadlockScenario is already active");
        }
        active.set(true);
        coordinator = new DeadlockCoordinator();

        workerA = new Thread(() -> runWorker(ctx, true), WORKER_A_NAME);
        workerB = new Thread(() -> runWorker(ctx, false), WORKER_B_NAME);
        detector = new Thread(() -> runDetector(ctx), DETECTOR_NAME);

        logger.log(ctx, "INFO", "IFE_SCENARIO_JAVA_THREAD_DEADLOCK_001", "ThreadDeadlockScenario",
                "activate", "ThreadDeadlockScenario.java", 47,
                "Scenario activated: two workers will acquire " + DeadlockCoordinator.RESOURCE_A_MARKER
                        + " and " + DeadlockCoordinator.RESOURCE_B_MARKER + " in opposite order",
                Map.of("workerA", WORKER_A_NAME, "workerB", WORKER_B_NAME));

        workerA.start();
        workerB.start();
        detector.start();
    }

    private void runWorker(CorrelationContext ctx, boolean aThenB) {
        try {
            if (aThenB) {
                coordinator.lockResourceAThenB();
            } else {
                coordinator.lockResourceBThenA();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.log(ctx, "INFO", "IFE_SCENARIO_JAVA_THREAD_DEADLOCK_001", "DeadlockCoordinator",
                    aThenB ? "lockResourceAThenB" : "lockResourceBThenA", "DeadlockCoordinator.java", 0,
                    "Worker interrupted during stop; releasing any held lock", Map.of());
        }
    }

    private void runDetector(CorrelationContext ctx) {
        ThreadMXBean threadMXBean = ManagementFactory.getThreadMXBean();
        while (active.get() && !Thread.currentThread().isInterrupted()) {
            long[] deadlocked = threadMXBean.findDeadlockedThreads();
            if (deadlocked != null && deadlocked.length > 0) {
                IfeDeadlockDetectedException detected = new IfeDeadlockDetectedException(
                        "Deadlock confirmed between " + WORKER_A_NAME + " and " + WORKER_B_NAME
                                + " over " + DeadlockCoordinator.RESOURCE_A_MARKER + " / " + DeadlockCoordinator.RESOURCE_B_MARKER);
                logger.log(ctx, "ERROR", "IFE_SCENARIO_JAVA_THREAD_DEADLOCK_001", "ThreadDeadlockScenario",
                        "runDetector", "ThreadDeadlockScenario.java", 78,
                        detected.getMessage(),
                        Map.of("deadlockedThreadCount", deadlocked.length,
                                "resourceAMarker", DeadlockCoordinator.RESOURCE_A_MARKER,
                                "resourceBMarker", DeadlockCoordinator.RESOURCE_B_MARKER));
                return;
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Override
    public synchronized void stop() {
        active.set(false);
        interruptAndJoin(workerA);
        interruptAndJoin(workerB);
        interruptAndJoin(detector);
    }

    private void interruptAndJoin(Thread thread) {
        if (thread == null) {
            return;
        }
        thread.interrupt();
        try {
            thread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isActive() {
        return active.get();
    }
}
