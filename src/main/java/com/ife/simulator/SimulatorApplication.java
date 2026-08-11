package com.ife.simulator;

import com.ife.simulator.configuration.ProductionEnvironmentGuard;
import com.ife.simulator.configuration.SimulationFlags;
import com.ife.simulator.configuration.SimulatorLimitsProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * IFE v1.0 Forensic Simulator (Java/JVM ecosystem).
 *
 * Deliberately triggers configurable runtime defects (memory retention, thread deadlock,
 * connection-pool exhaustion) and captures forensic artifacts from itself for testing the
 * separate IFE v1.0 incident-analysis tool. This process must never run against a real
 * environment - see {@link ProductionEnvironmentGuard} and SECURITY_AND_SAFETY.md.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SimulatorApplication {

    public static void main(String[] args) {
        String environmentName = System.getenv().getOrDefault("IFE_ENVIRONMENT_NAME", "local");
        ProductionEnvironmentGuard.enforce(environmentName);
        SpringApplication.run(SimulatorApplication.class, args);
    }
}
