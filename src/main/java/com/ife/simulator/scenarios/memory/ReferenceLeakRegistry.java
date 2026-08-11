package com.ife.simulator.scenarios.memory;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The defect itself: a static/global collection that accumulates {@link IfeLeakMarker}
 * entries and never removes them. This is the genuine retention point exercised by
 * JAVA-MEM-REFERENCE-LEAK-001 - a real, unbounded {@code ConcurrentHashMap} whose entries
 * remain strongly reachable for the life of the JVM process (or until {@link #clear()} is
 * invoked via the safety kill switch).
 */
@Component
public class ReferenceLeakRegistry {

    private static final ConcurrentHashMap<String, IfeLeakMarker> RETAINED = new ConcurrentHashMap<>();
    private final AtomicLong retainedBytes = new AtomicLong(0);

    public void retain(String key, IfeLeakMarker marker) {
        IfeLeakMarker previous = RETAINED.put(key, marker);
        if (previous == null) {
            retainedBytes.addAndGet(marker.payload().sizeBytes());
        }
    }

    public int size() {
        return RETAINED.size();
    }

    public long retainedBytesEstimate() {
        return retainedBytes.get();
    }

    /** Only invoked by the operator-facing kill switch ({@code /api/v1/scenarios/reset}). */
    public void clear() {
        RETAINED.clear();
        retainedBytes.set(0);
    }
}
