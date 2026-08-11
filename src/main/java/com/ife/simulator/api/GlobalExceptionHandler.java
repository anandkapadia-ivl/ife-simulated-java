package com.ife.simulator.api;

import com.ife.simulator.application.OrchestrationExceptions;
import com.ife.simulator.application.ScenarioRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(OrchestrationExceptions.SimulationDisabledException.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleSimulationDisabled(OrchestrationExceptions.SimulationDisabledException e) {
        return error(HttpStatus.FORBIDDEN, "SIMULATION_DISABLED", e.getMessage());
    }

    @ExceptionHandler(OrchestrationExceptions.ScenarioAlreadyActiveException.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleAlreadyActive(OrchestrationExceptions.ScenarioAlreadyActiveException e) {
        return error(HttpStatus.CONFLICT, "SCENARIO_ALREADY_ACTIVE", e.getMessage());
    }

    @ExceptionHandler(OrchestrationExceptions.ScenarioDisabledException.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleScenarioDisabled(OrchestrationExceptions.ScenarioDisabledException e) {
        return error(HttpStatus.CONFLICT, "SCENARIO_DISABLED", e.getMessage());
    }

    @ExceptionHandler(OrchestrationExceptions.UnknownRunException.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleUnknownRun(OrchestrationExceptions.UnknownRunException e) {
        return error(HttpStatus.NOT_FOUND, "UNKNOWN_RUN", e.getMessage());
    }

    @ExceptionHandler(ScenarioRegistry.UnknownScenarioException.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleUnknownScenario(ScenarioRegistry.UnknownScenarioException e) {
        return error(HttpStatus.NOT_FOUND, "UNKNOWN_SCENARIO", e.getMessage());
    }

    @ExceptionHandler(OrchestrationExceptions.RunScenarioMismatchException.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleMismatch(OrchestrationExceptions.RunScenarioMismatchException e) {
        return error(HttpStatus.BAD_REQUEST, "RUN_SCENARIO_MISMATCH", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleIllegalArgument(IllegalArgumentException e) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiDtos.ErrorResponse> handleGeneric(Exception e) {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", e.getMessage());
    }

    private ResponseEntity<ApiDtos.ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ApiDtos.ErrorResponse(code, message));
    }
}
