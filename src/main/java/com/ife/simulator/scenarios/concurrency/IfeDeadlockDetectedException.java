package com.ife.simulator.scenarios.concurrency;

/**
 * Raised (and logged, never actually thrown across a thread boundary - the deadlocked
 * threads are, by definition, stuck) by the deadlock detector once
 * {@code ThreadMXBean.findDeadlockedThreads()} confirms a real cycle. Its message carries
 * both lock-holder markers so it doubles as a correlation-evidence carrier in the logs.
 */
public class IfeDeadlockDetectedException extends RuntimeException {

    public IfeDeadlockDetectedException(String message) {
        super(message);
    }
}
