package com.ife.simulator.application;

/** Application-level failure conditions the API layer maps onto specific HTTP statuses. */
public final class OrchestrationExceptions {

    private OrchestrationExceptions() {
    }

    public static final class SimulationDisabledException extends RuntimeException {
        public SimulationDisabledException() {
            super("SIMULATION_DISABLED: set ENABLE_IFE_SIMULATION=true to start any scenario");
        }
    }

    public static final class ScenarioAlreadyActiveException extends RuntimeException {
        public ScenarioAlreadyActiveException(String activeScenarioId, String activeRunId) {
            super("SCENARIO_ALREADY_ACTIVE: scenario '" + activeScenarioId + "' is already ACTIVE under run '"
                    + activeRunId + "'. Isolated execution mode allows only one active scenario at a time - stop it first.");
        }
    }

    public static final class ScenarioDisabledException extends RuntimeException {
        public ScenarioDisabledException(String scenarioId) {
            super("SCENARIO_DISABLED: scenario '" + scenarioId + "' is disabled in the catalog");
        }
    }

    public static final class UnknownRunException extends RuntimeException {
        public UnknownRunException(String runId) {
            super("UNKNOWN_RUN: no run registered with ID '" + runId + "'");
        }
    }

    public static final class RunScenarioMismatchException extends RuntimeException {
        public RunScenarioMismatchException(String runId, String expected, String actual) {
            super("RUN_SCENARIO_MISMATCH: run '" + runId + "' belongs to scenario '" + expected
                    + "', not '" + actual + "'");
        }
    }
}
