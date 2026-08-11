package com.ife.simulator.infrastructure.mocks;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reusable in-process mock database connection pool (section 12.1). No real network or
 * database is involved - every "connection" is a plain in-memory object. Supports a
 * configurable fixed size and borrow timeout, and reports how many callers are currently
 * waiting so pool-exhaustion evidence can be logged.
 */
public class MockConnectionPool {

    private final BlockingQueue<MockDbConnection> available;
    private final List<MockDbConnection> allConnections = new CopyOnWriteArrayList<>();
    private final AtomicInteger waitingCallers = new AtomicInteger(0);
    private final int poolSize;

    public MockConnectionPool(int poolSize) {
        this.poolSize = poolSize;
        this.available = new ArrayBlockingQueue<>(poolSize);
        for (int i = 1; i <= poolSize; i++) {
            MockDbConnection connection = new MockDbConnection(i);
            allConnections.add(connection);
            available.add(connection);
        }
    }

    public MockDbConnection borrow(long timeout, TimeUnit unit) throws TimeoutException, InterruptedException {
        waitingCallers.incrementAndGet();
        try {
            MockDbConnection connection = available.poll(timeout, unit);
            if (connection == null) {
                throw new TimeoutException("No connection available within " + timeout + " " + unit);
            }
            connection.markBorrowed();
            return connection;
        } finally {
            waitingCallers.decrementAndGet();
        }
    }

    public void release(MockDbConnection connection) {
        connection.markReleased();
        available.offer(connection);
    }

    public int poolSize() {
        return poolSize;
    }

    public int availableCount() {
        return available.size();
    }

    public int borrowedCount() {
        return poolSize - available.size();
    }

    public int waitingCallers() {
        return waitingCallers.get();
    }

    public List<MockDbConnection> allConnections() {
        return List.copyOf(allConnections);
    }
}
