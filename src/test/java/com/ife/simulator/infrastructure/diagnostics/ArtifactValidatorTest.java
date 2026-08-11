package com.ife.simulator.infrastructure.diagnostics;

import com.ife.simulator.common.ChecksumUtil;
import com.ife.simulator.domain.ArtifactManifestEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArtifactValidatorTest {

    private final ArtifactValidator validator = new ArtifactValidator();

    @TempDir
    Path tempDir;

    @Test
    void reportsInvalidWhenFileIsMissing() {
        ArtifactManifestEntry entry = entryFor(tempDir.resolve("missing.hprof"), "memory", "native", "deadbeef");
        ArtifactValidationResult result = validator.validate(entry);
        assertFalse(result.fileExists());
        assertEquals("INVALID", result.overallStatus());
    }

    @Test
    void nativeHeapDumpWithPlausibleSignatureAndMatchingChecksumIsValid() throws IOException {
        Path file = tempDir.resolve("heap.hprof");
        Files.writeString(file, "JAVA PROFILE 1.0.1 fake content for testing", StandardCharsets.UTF_8);
        String sha256 = ChecksumUtil.sha256(file);

        ArtifactManifestEntry entry = entryFor(file, "memory", "native", sha256);
        ArtifactValidationResult result = validator.validate(entry);

        assertTrue(result.fileExists());
        assertTrue(result.nonEmpty());
        assertTrue(result.signaturePlausible());
        assertTrue(result.checksumMatches());
    }

    @Test
    void syntheticArtifactMustDeclareItselfSynthetic() throws IOException {
        Path file = tempDir.resolve("memory_synthetic_1KB.bin");
        Files.writeString(file, "SYNTHETIC MEMORY ARTIFACT - SIZE-STRESS ONLY", StandardCharsets.UTF_8);
        String sha256 = ChecksumUtil.sha256(file);

        ArtifactManifestEntry entry = entryFor(file, "memory", "synthetic", sha256);
        ArtifactValidationResult result = validator.validate(entry);

        assertTrue(result.signaturePlausible());
        assertEquals("SYNTHETIC_VALID", result.overallStatus());
    }

    @Test
    void mismatchedChecksumIsReportedAsInvalid() throws IOException {
        Path file = tempDir.resolve("heap2.hprof");
        Files.writeString(file, "JAVA PROFILE 1.0.1 fake content", StandardCharsets.UTF_8);

        ArtifactManifestEntry entry = entryFor(file, "memory", "native", "0000000000000000000000000000000000000000000000000000000000000000");
        ArtifactValidationResult result = validator.validate(entry);

        assertFalse(result.checksumMatches());
        assertEquals("INVALID", result.overallStatus());
    }

    @Test
    void nativeLogWithoutEventIdFieldIsFlaggedAsWarning() throws IOException {
        Path file = tempDir.resolve("plain.log");
        Files.writeString(file, "this is not structured JSON at all", StandardCharsets.UTF_8);
        String sha256 = ChecksumUtil.sha256(file);

        ArtifactManifestEntry entry = entryFor(file, "logs", "native", sha256);
        ArtifactValidationResult result = validator.validate(entry);

        assertFalse(result.signaturePlausible());
        assertEquals("VALID_WITH_WARNINGS", result.overallStatus());
    }

    private ArtifactManifestEntry entryFor(Path file, String artifactType, String mode, String sha256) {
        return new ArtifactManifestEntry(
                "artifact-1", artifactType, mode, file.getFileName().toString(), file.toString(), "fmt", ".ext", true,
                1000L, 1000L, 0.0, sha256, "test-capture", "2026-08-08T00:00:00Z", 1L, "21",
                "JAVA-MEM-REFERENCE-LEAK-001", "RUN-TEST", "CORR-RUN-TEST", "VALID", "IFE_JAVA_HPROF_PARSER");
    }
}
