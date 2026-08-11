package com.ife.simulator.domain;

public enum ScenarioCategory {
    MEMORY_RETENTION("memory-retention"),
    CONCURRENCY("concurrency"),
    RESOURCE_POOL("resource-pool");

    private final String wireValue;

    ScenarioCategory(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }
}
