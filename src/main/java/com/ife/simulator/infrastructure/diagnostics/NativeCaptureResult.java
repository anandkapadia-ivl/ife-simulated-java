package com.ife.simulator.infrastructure.diagnostics;

import java.nio.file.Path;

public record NativeCaptureResult(
        Path file,
        long requestedSizeBytes,
        long actualSizeBytes,
        double sizeDeviationPercent,
        String validationStatus,
        String captureMethod
) {
}
