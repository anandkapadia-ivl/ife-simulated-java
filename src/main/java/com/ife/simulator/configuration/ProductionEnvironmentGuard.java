package com.ife.simulator.configuration;

import java.util.List;
import java.util.Locale;

/**
 * Refuses to let the simulator start against anything that looks like a real environment.
 * Checked in {@code SimulatorApplication.main()} before the Spring context (and therefore
 * the HTTP listener) comes up.
 */
public final class ProductionEnvironmentGuard {

    private static final List<String> BLOCKED_SUBSTRINGS = List.of("production", "prod", "customer", "live");

    private ProductionEnvironmentGuard() {
    }

    public static void enforce(String environmentName) {
        if (environmentName == null) {
            return;
        }
        String normalized = environmentName.toLowerCase(Locale.ROOT);
        for (String blocked : BLOCKED_SUBSTRINGS) {
            if (normalized.contains(blocked)) {
                throw new IllegalStateException(
                        "IFE_SIMULATION_REFUSED: environment name '" + environmentName
                                + "' matches a blocked pattern ('" + blocked + "'). "
                                + "The IFE forensic simulator must never run against a production-like environment.");
            }
        }
    }
}
