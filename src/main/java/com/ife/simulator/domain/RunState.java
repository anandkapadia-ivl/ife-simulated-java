package com.ife.simulator.domain;

import com.ife.simulator.correlation.CorrelationContext;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Mutable, thread-safe state for a single scenario run, held for the run's lifetime. */
public class RunState {

    private final CorrelationContext correlation;
    private final Path runDirectory;
    private final AtomicReference<ScenarioStatus> status = new AtomicReference<>(ScenarioStatus.ACTIVE);
    private final List<TimelineEvent> timeline = new CopyOnWriteArrayList<>();
    private final String startedAt = java.time.Instant.now().toString();
    private volatile String stoppedAt;

    public RunState(CorrelationContext correlation, Path runDirectory) {
        this.correlation = correlation;
        this.runDirectory = runDirectory;
        recordEvent("START", "Scenario " + correlation.scenarioId() + " activated for run " + correlation.runId());
    }

    public CorrelationContext correlation() {
        return correlation;
    }

    public Path runDirectory() {
        return runDirectory;
    }

    public ScenarioStatus status() {
        return status.get();
    }

    public void setStatus(ScenarioStatus newStatus) {
        status.set(newStatus);
        if (newStatus == ScenarioStatus.STOPPED || newStatus == ScenarioStatus.FAILED) {
            stoppedAt = java.time.Instant.now().toString();
        }
    }

    public void recordEvent(String phase, String detail) {
        timeline.add(TimelineEvent.now(phase, detail));
    }

    public List<TimelineEvent> timeline() {
        return List.copyOf(timeline);
    }

    public String startedAt() {
        return startedAt;
    }

    public String stoppedAt() {
        return stoppedAt;
    }
}
