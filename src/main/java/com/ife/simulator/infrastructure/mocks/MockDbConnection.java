package com.ife.simulator.infrastructure.mocks;

import java.time.Instant;

/** A fake, purely in-process "database connection" - no socket, no real database. */
public final class MockDbConnection {

    private final int connectionId;
    private volatile String holderThreadName;
    private volatile String borrowedAt;

    public MockDbConnection(int connectionId) {
        this.connectionId = connectionId;
    }

    public int connectionId() {
        return connectionId;
    }

    public void markBorrowed() {
        this.holderThreadName = Thread.currentThread().getName();
        this.borrowedAt = Instant.now().toString();
    }

    public void markReleased() {
        this.holderThreadName = null;
        this.borrowedAt = null;
    }

    public String holderThreadName() {
        return holderThreadName;
    }

    public String borrowedAt() {
        return borrowedAt;
    }
}
