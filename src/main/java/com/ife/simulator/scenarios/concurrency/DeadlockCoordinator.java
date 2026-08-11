package com.ife.simulator.scenarios.concurrency;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Genuine lock-order-inversion deadlock: worker A locks resource-A then resource-B; worker B
 * locks resource-B then resource-A. A {@link CyclicBarrier} forces both threads to hold their
 * first lock before either attempts the second, guaranteeing the deadlock deterministically
 * rather than leaving it to thread-scheduling luck.
 *
 * {@link ReentrantLock#lockInterruptibly()} is used (rather than {@code synchronized}) so the
 * scenario remains stoppable via {@code Thread.interrupt()} - a plain monitor deadlock cannot
 * be unstuck by any in-process command, which would violate the safety requirement that every
 * scenario be stoppable on demand. The deadlock is still fully genuine and is reported by the
 * JVM's own {@code ThreadMXBean.findDeadlockedThreads()} (ownable-synchronizer detection).
 */
public class DeadlockCoordinator {

    public static final String RESOURCE_A_MARKER = "IfeDeadlockResourceA";
    public static final String RESOURCE_B_MARKER = "IfeDeadlockResourceB";

    private final ReentrantLock resourceA = new ReentrantLock();
    private final ReentrantLock resourceB = new ReentrantLock();
    private final CyclicBarrier bothHoldFirstLock = new CyclicBarrier(2);

    public ReentrantLock resourceA() {
        return resourceA;
    }

    public ReentrantLock resourceB() {
        return resourceB;
    }

    public void lockResourceAThenB() throws InterruptedException {
        resourceA.lockInterruptibly();
        try {
            awaitBarrierQuietly();
            Thread.sleep(50);
            resourceB.lockInterruptibly();
            try {
                // Unreachable while both worker threads are alive - reaching here means no deadlock occurred this cycle.
            } finally {
                resourceB.unlock();
            }
        } finally {
            resourceA.unlock();
        }
    }

    public void lockResourceBThenA() throws InterruptedException {
        resourceB.lockInterruptibly();
        try {
            awaitBarrierQuietly();
            Thread.sleep(50);
            resourceA.lockInterruptibly();
            try {
                // Unreachable while both worker threads are alive - reaching here means no deadlock occurred this cycle.
            } finally {
                resourceA.unlock();
            }
        } finally {
            resourceB.unlock();
        }
    }

    private void awaitBarrierQuietly() throws InterruptedException {
        try {
            bothHoldFirstLock.await();
        } catch (java.util.concurrent.BrokenBarrierException e) {
            throw new InterruptedException("Deadlock barrier broken during shutdown");
        }
    }
}
