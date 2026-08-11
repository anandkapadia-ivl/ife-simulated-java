package com.ife.simulator.infrastructure.diagnostics;

import java.util.List;

public record ArtifactValidationResult(
        String artifactId,
        String filename,
        boolean fileExists,
        boolean nonEmpty,
        boolean signaturePlausible,
        boolean checksumMatches,
        String overallStatus,
        List<String> details
) {
}
