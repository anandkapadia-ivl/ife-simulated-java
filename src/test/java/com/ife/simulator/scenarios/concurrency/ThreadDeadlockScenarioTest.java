package com.ife.simulator.scenarios.concurrency;

import com.ife.simulator.correlation.CorrelationContext;
import com.ife.simulator.correlation.CorrelationLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ThreadDeadlockScenarioTest {

    private final ThreadDeadlockScenario scenario = new ThreadDeadlockScenario(mock(CorrelationLogger.class));

    @AfterEach
    void tearDown() {
        scenario.stop();
    }

    @Test
    void activateProducesAGenuineJvmDeadlockThatStopCanUnstick() throws InterruptedException {
        CorrelationContext ctx = new CorrelationContext("RUN-TEST-DEADLOCK", ThreadDeadlockScenario.SCENARIO_ID,
                "CORR-RUN-TEST-DEADLOCK", 1L, 42L);

        scenario.activate(ctx);
        assertTrue(scenario.isActive());

        ThreadMXBean threadMXBean = ManagementFactory.getThreadMXBean();
        long deadline = System.currentTimeMillis() + 8000;
        long[] deadlocked = null;
        while (System.currentTimeMillis() < deadline) {
            deadlocked = threadMXBean.findDeadlockedThreads();
            if (deadlocked != null && deadlocked.length > 0) {
                break;
            }
            Thread.sleep(100);
        }

        assertTrue(deadlocked != null && deadlocked.length == 2,
                "expected the JVM to report exactly the two deadlocked worker threads");

        boolean foundWorkerA = false;
        boolean foundWorkerB = false;
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (ThreadDeadlockScenario.WORKER_A_NAME.equals(thread.getName())) {
                foundWorkerA = true;
            }
            if (ThreadDeadlockScenario.WORKER_B_NAME.equals(thread.getName())) {
                foundWorkerB = true;
            }
        }
        assertTrue(foundWorkerA && foundWorkerB, "both named deadlock worker threads must be present");

        // A plain synchronized-monitor deadlock could never be unstuck; ReentrantLock.lockInterruptibly()
        // lets stop() interrupt both workers out of the deadlock deterministically.
        scenario.stop();
        assertFalse(scenario.isActive());
    }
}
