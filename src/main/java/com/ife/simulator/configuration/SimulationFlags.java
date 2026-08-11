package com.ife.simulator.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ife.simulation")
public record SimulationFlags(
        boolean enabled,
        String environmentName,
        long randomSeed
) {
}
