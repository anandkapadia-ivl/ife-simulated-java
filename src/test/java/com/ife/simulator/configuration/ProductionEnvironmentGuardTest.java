package com.ife.simulator.configuration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProductionEnvironmentGuardTest {

    @ParameterizedTest
    @ValueSource(strings = {"production", "PRODUCTION", "prod", "prod-us-east", "customer", "customer-facing", "live", "go-live"})
    void refusesProductionLikeEnvironmentNames(String environmentName) {
        assertThrows(IllegalStateException.class, () -> ProductionEnvironmentGuard.enforce(environmentName));
    }

    @ParameterizedTest
    @ValueSource(strings = {"local", "dev", "staging", "qa", "test", "ci"})
    void allowsNonProductionEnvironmentNames(String environmentName) {
        assertDoesNotThrow(() -> ProductionEnvironmentGuard.enforce(environmentName));
    }

    @Test
    void allowsNullEnvironmentName() {
        assertDoesNotThrow(() -> ProductionEnvironmentGuard.enforce(null));
    }
}
